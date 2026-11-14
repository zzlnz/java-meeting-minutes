package com.zhanshuihua.meeting.ai.service;

import com.zhanshuihua.meeting.ai.asr.TranscribeService;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.MinutesPipeline;
import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
import com.zhanshuihua.meeting.ai.pipeline.TranscriptCorrector;
import com.zhanshuihua.meeting.ai.pipeline.UserRef;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.service.MinutesService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.service.TodoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 异步执行器：状态机每一步都落库，前端轮询 ai_task 就能看到进度。
 * 真实链路：whisper 转写 -> 切块 -> 逐块 LLM 抽取 -> LLM 归并 -> 规则归一化 -> 落纪要草稿。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTaskRunner {

    private final AiTaskMapper taskMapper;
    private final MeetingService meetingService;
    private final MinutesService minutesService;
    private final TodoService todoService;
    private final TranscribeService transcribeService;
    private final MinutesPipeline pipeline;
    private final TranscriptCorrector corrector;
    private final AiTraceService traceService;
    private final SysUserMapper userMapper;
    private final MeetingFileMapper fileMapper;

    @Async("aiExecutor")
    public void run(Long taskId) {
        AiTask t = taskMapper.selectById(taskId);
        if (t == null) {
            return;
        }
        long start = System.currentTimeMillis();
        t.setStartedAt(LocalDateTime.now());
        t.setStatus("QUEUED");
        taskMapper.updateById(t);

        try {
            // ① 转写
            step(t, "TRANSCRIBING", "TRANSCRIBE", 10);
            Meeting meeting = meetingService.getMeeting(t.getBizId());
            String transcript;
            boolean existing = StringUtils.hasText(meeting.getTranscript());
            if (existing) {
                transcript = meeting.getTranscript();
            } else {
                if (!StringUtils.hasText(meeting.getAudioPath())) {
                    throw new BizException("该会议既没有录音也没有文字稿");
                }
                transcript = transcribeService.transcribe(meeting.getAudioPath());
            }
            traceService.artifact(taskId, "TRANSCRIBE_RAW", transcript);
            // ASR 同音字纠错，纠错后的文本才进入切块和模型
            transcript = corrector.correct(transcript);
            traceService.artifact(taskId, "TRANSCRIBE", transcript);
            if (!existing) {
                meetingService.applyTranscript(meeting.getId(), transcript, "ASR");
            }

            // ② 切块
            step(t, "SEGMENTING", "SEGMENT", 20);
            List<String> chunks = pipeline.segment(transcript);
            if (chunks.isEmpty()) {
                throw new BizException("转写文本为空，无法抽取");
            }
            traceService.artifact(taskId, "SEGMENT", Map.of("count", chunks.size(), "chunks", chunks));

            List<UserRef> whitelist = buildWhitelist(meeting);
            List<String> names = whitelist.stream().map(UserRef::name).distinct().toList();
            log.info("任务 {} 转写 {} 字，切成 {} 块，白名单 {}", t.getTaskNo(), transcript.length(),
                    chunks.size(), names);

            // ③ 逐块抽取
            step(t, "EXTRACTING", "EXTRACT", 30);
            List<AiMinutesJson> parts = new ArrayList<>();
            for (int i = 0; i < chunks.size(); i++) {
                parts.add(pipeline.extract(taskId, meeting, chunks.get(i), i + 1, chunks.size(), names));
                int progress = 30 + (int) Math.round((i + 1) * 30.0 / chunks.size());
                step(t, "EXTRACTING", "EXTRACT", Math.min(progress, 62));
            }

            // ④ 归并（失败自动退化为本地合并）
            step(t, "MERGING", "MERGE", 70);
            AiMinutesJson merged = pipeline.merge(taskId, meeting, parts);

            // ⑤ 归一化：人名对齐 + 日期换算 + 去重 + 置信度
            step(t, "NORMALIZING", "NORMALIZE", 85);
            NormalizedMinutes normalized = pipeline.normalize(merged, meeting, whitelist, transcript);
            traceService.artifact(taskId, "NORMALIZE", normalized);

            Long minutesId = minutesService.saveAiDraft(meeting.getId(), normalized, taskId);
            Long creatorId = meeting.getOrganizerId() == null ? 1L : meeting.getOrganizerId();
            int todoCount = todoService.createAiTodos(meeting.getId(), minutesId, normalized.getTodos(), creatorId);
            meetingService.markMinutesPending(meeting.getId());

            traceService.artifact(taskId, "RESULT",
                    Map.of("minutesId", minutesId, "todoCount", todoCount));

            t.setStatus("SUCCESS");
            t.setStage("DONE");
            t.setProgress(100);
            t.setErrorMsg(null);
            t.setCostMs(System.currentTimeMillis() - start);
            t.setFinishedAt(LocalDateTime.now());
            taskMapper.updateById(t);
            markFileStatus(t.getTaskNo(), "SUCCESS", null);
            log.info("AI 任务成功 taskNo={} cost={}ms minutes={} todos={}",
                    t.getTaskNo(), t.getCostMs(), minutesId, todoCount);
        } catch (Exception e) {
            log.error("AI 任务失败 taskNo={}", t.getTaskNo(), e);
            t.setStatus("FAILED");
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            t.setErrorMsg(msg.length() > 900 ? msg.substring(0, 900) : msg);
            t.setCostMs(System.currentTimeMillis() - start);
            t.setFinishedAt(LocalDateTime.now());
            taskMapper.updateById(t);
            markFileStatus(t.getTaskNo(), "FAILED", msg.length() > 500 ? msg.substring(0, 500) : msg);
        }
    }

    /** 解析完成后同步 meeting_file 的解析状态 */
    private void markFileStatus(String taskNo, String status, String errorMsg) {
        if (!StringUtils.hasText(taskNo)) {
            return;
        }
        MeetingFile f = fileMapper.selectOne(com.baomidou.mybatisplus.core.toolkit.Wrappers
                .<MeetingFile>lambdaQuery()
                .eq(MeetingFile::getTaskNo, taskNo)
                .last("LIMIT 1"));
        if (f == null) {
            return;
        }
        f.setParseStatus(status);
        f.setErrorMsg(errorMsg);
        fileMapper.updateById(f);
    }

    private List<UserRef> buildWhitelist(Meeting meeting) {
        Map<Long, String> names = new LinkedHashMap<>();
        if (meeting.getOrganizerId() != null) {
            SysUser organizer = userMapper.selectById(meeting.getOrganizerId());
            if (organizer != null) {
                names.put(organizer.getId(), organizer.getName());
            }
        }
        meetingService.participantUsers(meeting.getId())
                .forEach(u -> names.putIfAbsent(u.getId(), u.getName()));
        return names.entrySet().stream()
                .map(e -> new UserRef(e.getKey(), e.getValue()))
                .toList();
    }

    private void step(AiTask t, String status, String stage, int progress) {
        t.setStatus(status);
        t.setStage(stage);
        t.setProgress(progress);
        taskMapper.updateById(t);
    }
}
