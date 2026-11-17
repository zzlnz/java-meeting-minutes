package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.asr.TranscribeService;
import com.zhanshuihua.meeting.ai.dto.BatchSourceFile;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.FileExtract;
import com.zhanshuihua.meeting.ai.pipeline.MinutesPipeline;
import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
import com.zhanshuihua.meeting.ai.pipeline.TranscriptCorrector;
import com.zhanshuihua.meeting.ai.pipeline.UserRef;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.file.service.FileContentReader;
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
 * 单文件：转写/读取 -> 切块 -> 抽取 -> 归并 -> 归一化。
 * 批量：逐文件执行上述流程 -> 跨文件归并 -> 一份统一纪要草稿。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTaskRunner {

    private final AiTaskMapper taskMapper;
    private final AiBatchItemMapper batchItemMapper;
    private final MeetingService meetingService;
    private final MinutesService minutesService;
    private final TodoService todoService;
    private final TranscribeService transcribeService;
    private final MinutesPipeline pipeline;
    private final TranscriptCorrector corrector;
    private final AiTraceService traceService;
    private final SysUserMapper userMapper;
    private final MeetingFileMapper fileMapper;
    private final FileContentReader contentReader;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Async("aiExecutor")
    public void run(Long taskId) {
        AiTask t = taskMapper.selectById(taskId);
        if (t == null) {
            return;
        }
        long start = System.currentTimeMillis();
        t.setStartedAt(LocalDateTime.now());
        t.setStatus("QUEUED");
        t.setStage("QUEUED");
        taskMapper.updateById(t);
        try {
            if (isBatch(t)) {
                runBatch(t, start);
            } else {
                runSingle(t, start);
            }
        } catch (Exception e) {
            log.error("AI 任务失败 taskNo={}", t.getTaskNo(), e);
            failTask(t, e, start);
        }
    }

    /* ================= 单文件 ================= */

    private void runSingle(AiTask t, long start) {
        MeetingFile file = findFileByTaskNo(t.getTaskNo());

        // ① 转写 / 读取文字稿
        step(t, "TRANSCRIBING", "TRANSCRIBE", 10);
        updateFileStatusByTaskNo(t.getTaskNo(), "TRANSCRIBING", null);
        Meeting meeting = meetingService.getMeeting(t.getBizId());
        // 会议级“整理纪要”入口不会把 taskNo 写回文件；按 audio_path 找回源文件，
        // 否则 ASR 分句只存在内存里，文件预览永远拿不到 segments。
        if (file == null) {
            file = findByMeetingAudio(meeting);
            if (file != null) {
                file.setTaskNo(t.getTaskNo());
                file.setParseStatus("TRANSCRIBING");
                fileMapper.updateById(file);
            }
        }
        String transcript;
        String segmentsJson = null;
        boolean existing = StringUtils.hasText(meeting.getTranscript());
        if (existing) {
            transcript = meeting.getTranscript();
            segmentsJson = file == null ? null : file.getTranscriptSegments();
        } else {
            if (!StringUtils.hasText(meeting.getAudioPath())) {
                throw new BizException("该会议既没有录音也没有文字稿");
            }
            com.zhanshuihua.meeting.ai.asr.TranscribeResult tr =
                    transcribeService.transcribeDetail(meeting.getAudioPath());
            transcript = tr.text();
            segmentsJson = tr.segmentsJson();
        }
        traceService.artifact(t.getId(), "TRANSCRIBE_RAW", transcript);
        transcript = corrector.correct(transcript);
        segmentsJson = correctSegments(segmentsJson);
        traceService.artifact(t.getId(), "TRANSCRIBE", transcript);
        if (!existing) {
            meetingService.applyTranscript(meeting.getId(), transcript, "ASR");
        }
        if (file != null) {
            String source = existing
                    ? (StringUtils.hasText(file.getContentSource()) ? file.getContentSource() : "MANUAL")
                    : "ASR";
            saveFileContent(file, transcript, source, segmentsJson);
        }

        // ② 切块
        step(t, "SEGMENTING", "SEGMENT", 20);
        List<String> chunks = pipeline.segment(transcript);
        if (chunks.isEmpty()) {
            throw new BizException("转写文本为空，无法抽取");
        }
        traceService.artifact(t.getId(), "SEGMENT", Map.of("count", chunks.size(), "chunks", chunks));

        List<UserRef> whitelist = buildWhitelist(meeting);
        List<String> names = whitelist.stream().map(UserRef::name).distinct().toList();
        log.info("任务 {} 转写 {} 字，切成 {} 块，白名单 {}", t.getTaskNo(), transcript.length(),
                chunks.size(), names);

        // ③ 逐块抽取
        step(t, "EXTRACTING", "EXTRACT", 30);
        updateFileStatusByTaskNo(t.getTaskNo(), "EXTRACTING", null);
        List<AiMinutesJson> parts = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            parts.add(pipeline.extract(t.getId(), meeting, chunks.get(i), i + 1, chunks.size(), names));
            int progress = 30 + (int) Math.round((i + 1) * 30.0 / chunks.size());
            step(t, "EXTRACTING", "EXTRACT", Math.min(progress, 62));
        }

        // ④ 归并（失败自动退化为本地合并）
        step(t, "MERGING", "MERGE", 70);
        AiMinutesJson merged = pipeline.merge(t.getId(), meeting, parts);
        if (file != null) {
            attachSource(merged, file.getOriginalName());
        }

        // ⑤ 归一化：人名对齐 + 日期换算 + 去重 + 置信度
        step(t, "NORMALIZING", "NORMALIZE", 85);
        NormalizedMinutes normalized = pipeline.normalize(merged, meeting, whitelist, transcript);
        normalized.setConflicts(merged.getConflicts());
        traceService.artifact(t.getId(), "NORMALIZE", normalized);

        List<BatchSourceFile> sources = file == null ? null : List.of(sourceFile(file, "SUCCESS"));
        Long minutesId = minutesService.saveAiDraft(meeting.getId(), normalized, t.getId(),
                sources, merged.getConflicts(), null);
        Long creatorId = meeting.getOrganizerId() == null ? 1L : meeting.getOrganizerId();
        int todoCount = todoService.createAiTodos(meeting.getId(), minutesId, normalized.getTodos(), creatorId);
        meetingService.markMinutesPending(meeting.getId());

        traceService.artifact(t.getId(), "RESULT",
                Map.of("minutesId", minutesId, "todoCount", todoCount));

        t.setStatus("SUCCESS");
        t.setStage("DONE");
        t.setProgress(100);
        t.setErrorMsg(null);
        t.setCostMs(System.currentTimeMillis() - start);
        t.setFinishedAt(LocalDateTime.now());
        t.setCurrentFile(null);
        taskMapper.updateById(t);
        clearCurrentFile(t);
        markFileStatus(t.getTaskNo(), "SUCCESS", null);
        log.info("AI 任务成功 taskNo={} cost={}ms minutes={} todos={}",
                t.getTaskNo(), t.getCostMs(), minutesId, todoCount);
    }

    /* ================= 批量 ================= */

    private void runBatch(AiTask t, long start) {
        List<AiBatchItem> items = loadItems(t.getTaskNo());
        if (items.isEmpty()) {
            throw new BizException("批量任务没有文件");
        }
        Meeting meeting = meetingService.getMeeting(t.getBizId());
        List<UserRef> whitelist = buildWhitelist(meeting);
        List<String> names = whitelist.stream().map(UserRef::name).distinct().toList();

        t.setStatus("TRANSCRIBING");
        t.setStage("TRANSCRIBE");
        t.setProgress(5);
        t.setCurrentFile(items.get(0).getFileName());
        taskMapper.updateById(t);

        int total = items.size();
        for (int index = 0; index < total; index++) {
            AiBatchItem item = items.get(index);
            try {
                processBatchItem(t, meeting, item, names, index, total);
                t.setBatchSucceeded(safe(t.getBatchSucceeded()) + 1);
            } catch (Exception e) {
                markItemFailed(item, e);
                t.setBatchFailed(safe(t.getBatchFailed()) + 1);
                log.warn("批量任务文件失败 taskNo={} file={}：{}",
                        t.getTaskNo(), item.getFileName(), e.getMessage());
            }
            t.setProgress(5 + (int) Math.round((index + 1) * 70.0 / total));
            t.setCurrentFile(index + 1 < total ? items.get(index + 1).getFileName() : null);
            taskMapper.updateById(t);
        }

        if (safe(t.getBatchSucceeded()) == 0) {
            throw new BizException("所有文件解析失败，请检查文件后重试");
        }

        t.setStatus("MERGING");
        t.setStage("MERGE");
        t.setProgress(80);
        t.setCurrentFile(null);
        taskMapper.updateById(t);

        List<AiBatchItem> latest = loadItems(t.getTaskNo());
        List<FileExtract> extracts = new ArrayList<>();
        StringBuilder combined = new StringBuilder();
        for (AiBatchItem item : latest) {
            if (!"SUCCESS".equals(item.getStatus()) || !StringUtils.hasText(item.getExtractJson())) {
                continue;
            }
            try {
                AiMinutesJson result = objectMapper.readValue(item.getExtractJson(), AiMinutesJson.class);
                extracts.add(new FileExtract(item.getFileId(), item.getFileName(),
                        item.getCategory(), result));
            } catch (Exception e) {
                log.warn("批量文件抽取结果解析失败 file={}：{}", item.getFileName(), e.getMessage());
            }
            MeetingFile f = fileMapper.selectById(item.getFileId());
            if (f != null && StringUtils.hasText(f.getContent())) {
                combined.append("【").append(item.getFileName()).append("】\n")
                        .append(f.getContent()).append("\n\n");
            }
        }
        if (extracts.isEmpty()) {
            throw new BizException("没有可归并的文件结果");
        }

        AiMinutesJson merged = pipeline.mergeFiles(t.getId(), meeting, extracts);
        t.setStatus("NORMALIZING");
        t.setStage("NORMALIZE");
        t.setProgress(90);
        taskMapper.updateById(t);

        NormalizedMinutes normalized = pipeline.normalize(merged, meeting, whitelist, combined.toString());
        normalized.setConflicts(merged.getConflicts());

        List<BatchSourceFile> sources = latest.stream().map(this::sourceFile).toList();
        Long minutesId = minutesService.saveAiDraft(t.getBizId(), normalized, t.getId(),
                sources, merged.getConflicts(), t.getTaskNo());
        Long creatorId = meeting.getOrganizerId() == null ? 1L : meeting.getOrganizerId();
        int todoCount = todoService.createAiTodos(meeting.getId(), minutesId, normalized.getTodos(), creatorId);
        meetingService.markMinutesPending(meeting.getId());

        int succeeded = safe(t.getBatchSucceeded());
        int failed = safe(t.getBatchFailed());
        traceService.artifact(t.getId(), "BATCH_RESULT", Map.of(
                "minutesId", minutesId, "todoCount", todoCount,
                "succeeded", succeeded, "failed", failed));

        t.setStatus(failed > 0 ? "PARTIAL_SUCCESS" : "SUCCESS");
        t.setStage("DONE");
        t.setProgress(100);
        t.setErrorMsg(failed > 0 ? failed + " 个文件解析失败，未纳入本次纪要" : null);
        t.setCostMs(System.currentTimeMillis() - start);
        t.setFinishedAt(LocalDateTime.now());
        t.setCurrentFile(null);
        taskMapper.updateById(t);
        clearCurrentFile(t);
        log.info("批量任务完成 taskNo={} succeeded={} failed={} cost={}ms minutes={}",
                t.getTaskNo(), succeeded, failed, t.getCostMs(), minutesId);
    }

    private void processBatchItem(AiTask t, Meeting meeting, AiBatchItem item,
                                  List<String> names, int index, int total) throws Exception {
        boolean audio = "AUDIO".equals(item.getCategory());
        item.setStatus(audio ? "TRANSCRIBING" : "EXTRACTING");
        item.setStage(audio ? "TRANSCRIBE" : "READ");
        item.setProgress(5);
        batchItemMapper.updateById(item);
        t.setStatus(audio ? "TRANSCRIBING" : "EXTRACTING");
        t.setStage(audio ? "TRANSCRIBE" : "EXTRACT");
        taskMapper.updateById(t);
        updateFileStatus(item.getFileId(), item.getStatus(), null);

        MeetingFile file = fileMapper.selectById(item.getFileId());
        if (file == null) {
            throw new BizException("文件不存在或已被删除");
        }

        String transcript;
        String segmentsJson = null;
        if (audio) {
            // 已成功转写过的文件直接复用，避免重跑时重复调用 ASR
            if (StringUtils.hasText(file.getContent())) {
                transcript = file.getContent();
                segmentsJson = file.getTranscriptSegments();
            } else {
                com.zhanshuihua.meeting.ai.asr.TranscribeResult tr =
                        transcribeService.transcribeDetail(file.getFilePath());
                transcript = tr.text();
                segmentsJson = tr.segmentsJson();
            }
        } else {
            transcript = StringUtils.hasText(file.getContent())
                    ? file.getContent() : contentReader.readText(file);
        }
        if (!StringUtils.hasText(transcript)) {
            throw new BizException("文件内容为空");
        }

        String corrected = corrector.correct(transcript);
        saveFileContent(file, corrected, audio ? "ASR" : "MANUAL", correctSegments(segmentsJson));

        item.setProgress(15);
        batchItemMapper.updateById(item);

        List<String> chunks = pipeline.segment(corrected);
        if (chunks.isEmpty()) {
            throw new BizException("文件文本为空，无法抽取");
        }

        item.setStatus("EXTRACTING");
        item.setStage("EXTRACT");
        batchItemMapper.updateById(item);
        t.setStatus("EXTRACTING");
        t.setStage("EXTRACT");
        taskMapper.updateById(t);

        List<AiMinutesJson> parts = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            parts.add(pipeline.extract(t.getId(), meeting, chunks.get(i), i + 1, chunks.size(), names));
            item.setProgress(15 + (int) Math.round((i + 1) * 70.0 / chunks.size()));
            batchItemMapper.updateById(item);
            // 逐块续期，避免长文件被超时回收
            int base = 5 + (int) Math.round(index * 70.0 / total);
            int span = (int) Math.round(70.0 / total);
            t.setProgress(Math.min(75, base + (int) Math.round(item.getProgress() * span / 100.0)));
            taskMapper.updateById(t);
        }

        AiMinutesJson part = pipeline.merge(t.getId(), meeting, parts);
        attachSource(part, item.getFileName());
        item.setExtractJson(objectMapper.writeValueAsString(part));
        item.setStatus("SUCCESS");
        item.setStage("DONE");
        item.setProgress(100);
        item.setErrorMsg(null);
        batchItemMapper.updateById(item);
        updateFileStatus(item.getFileId(), "SUCCESS", null);
        log.info("批量文件完成 taskNo={} file={} chunks={}",
                t.getTaskNo(), item.getFileName(), chunks.size());
    }

    private void failTask(AiTask t, Exception e, long start) {
        String msg = errorMessage(e);
        t.setStatus("FAILED");
        t.setErrorMsg(msg.length() > 900 ? msg.substring(0, 900) : msg);
        t.setCostMs(System.currentTimeMillis() - start);
        t.setFinishedAt(LocalDateTime.now());
        t.setCurrentFile(null);
        taskMapper.updateById(t);
        clearCurrentFile(t);

        if (isBatch(t)) {
            for (AiBatchItem item : loadItems(t.getTaskNo())) {
                if (!"SUCCESS".equals(item.getStatus())) {
                    item.setStatus("FAILED");
                    item.setStage("FAILED");
                    item.setErrorMsg(msg.length() > 500 ? msg.substring(0, 500) : msg);
                    batchItemMapper.updateById(item);
                    updateFileStatus(item.getFileId(), "FAILED", item.getErrorMsg());
                }
            }
        } else {
            markFileStatus(t.getTaskNo(), "FAILED", msg.length() > 500 ? msg.substring(0, 500) : msg);
        }
    }

    private void markItemFailed(AiBatchItem item, Exception e) {
        String msg = errorMessage(e);
        item.setStatus("FAILED");
        item.setStage("FAILED");
        item.setErrorMsg(msg.length() > 500 ? msg.substring(0, 500) : msg);
        batchItemMapper.updateById(item);
        updateFileStatus(item.getFileId(), "FAILED", item.getErrorMsg());
    }

    private String errorMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /* ================= 通用 ================= */

    private boolean isBatch(AiTask t) {
        return t.getBatchTotal() != null && t.getBatchTotal() > 0;
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private List<AiBatchItem> loadItems(String taskNo) {
        return batchItemMapper.selectList(Wrappers.<AiBatchItem>lambdaQuery()
                .eq(AiBatchItem::getBatchTaskNo, taskNo)
                .orderByAsc(AiBatchItem::getId));
    }

    private MeetingFile findFileByTaskNo(String taskNo) {
        if (!StringUtils.hasText(taskNo)) {
            return null;
        }
        return fileMapper.selectOne(Wrappers.<MeetingFile>lambdaQuery()
                .eq(MeetingFile::getTaskNo, taskNo)
                .last("LIMIT 1"));
    }

    /** 会议级 AI 任务的源录音：audio_path 与 meeting_file.file_path 一致。 */
    private MeetingFile findByMeetingAudio(Meeting meeting) {
        if (meeting == null || !StringUtils.hasText(meeting.getAudioPath())) {
            return null;
        }
        return fileMapper.selectOne(Wrappers.<MeetingFile>lambdaQuery()
                .eq(MeetingFile::getMeetingId, meeting.getId())
                .eq(MeetingFile::getFilePath, meeting.getAudioPath())
                .orderByDesc(MeetingFile::getId)
                .last("LIMIT 1"));
    }

    private void saveFileContent(MeetingFile file, String content, String source) {
        saveFileContent(file, content, source, null);
    }

    /** 分句文本也走一次术语纠错，保证预览与正文一致。 */
    private String correctSegments(String segmentsJson) {
        if (!StringUtils.hasText(segmentsJson)) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> segments = objectMapper.readValue(segmentsJson, List.class);
            for (Map<String, Object> segment : segments) {
                Object text = segment.get("text");
                if (text != null) {
                    segment.put("text", corrector.correct(String.valueOf(text)));
                }
            }
            return objectMapper.writeValueAsString(segments);
        } catch (Exception e) {
            return segmentsJson;
        }
    }

    private void saveFileContent(MeetingFile file, String content, String source, String segmentsJson) {
        file.setContent(content);
        file.setContentSource(source);
        if (StringUtils.hasText(segmentsJson)) {
            file.setTranscriptSegments(segmentsJson);
        }
        fileMapper.updateById(file);
    }

    private void updateFileStatus(Long fileId, String status, String errorMsg) {
        if (fileId == null) {
            return;
        }
        var update = Wrappers.<MeetingFile>lambdaUpdate()
                .eq(MeetingFile::getId, fileId)
                .set(MeetingFile::getParseStatus, status);
        if (errorMsg == null) {
            update.set(MeetingFile::getErrorMsg, null);
        } else {
            update.set(MeetingFile::getErrorMsg, errorMsg);
        }
        fileMapper.update(null, update);
    }

    private void updateFileStatusByTaskNo(String taskNo, String status, String errorMsg) {
        if (!StringUtils.hasText(taskNo)) {
            return;
        }
        var update = Wrappers.<MeetingFile>lambdaUpdate()
                .eq(MeetingFile::getTaskNo, taskNo)
                .set(MeetingFile::getParseStatus, status);
        if (errorMsg == null) {
            update.set(MeetingFile::getErrorMsg, null);
        } else {
            update.set(MeetingFile::getErrorMsg, errorMsg);
        }
        fileMapper.update(null, update);
    }

    private void markFileStatus(String taskNo, String status, String errorMsg) {
        if (!StringUtils.hasText(taskNo)) {
            return;
        }
        updateFileStatusByTaskNo(taskNo, status, errorMsg);
    }

    private void attachSource(AiMinutesJson json, String fileName) {
        if (json == null || !StringUtils.hasText(fileName)) {
            return;
        }
        if (json.getTopics() != null) {
            for (AiMinutesJson.Topic topic : json.getTopics()) {
                topic.setSourceFiles(mergeSource(topic.getSourceFiles(), fileName));
            }
        }
        if (json.getDecisions() != null) {
            for (AiMinutesJson.Decision decision : json.getDecisions()) {
                decision.setSourceFiles(mergeSource(decision.getSourceFiles(), fileName));
            }
        }
        if (json.getTodos() != null) {
            for (AiMinutesJson.TodoCandidate todo : json.getTodos()) {
                if (!StringUtils.hasText(todo.getSourceFile())) {
                    todo.setSourceFile(fileName);
                }
            }
        }
    }

    private List<String> mergeSource(List<String> sources, String fileName) {
        List<String> result = sources == null ? new ArrayList<>() : new ArrayList<>(sources);
        if (!result.contains(fileName)) {
            result.add(fileName);
        }
        return result;
    }

    private BatchSourceFile sourceFile(MeetingFile file, String status) {
        BatchSourceFile source = new BatchSourceFile();
        source.setFileId(file.getId());
        source.setFileName(file.getOriginalName());
        source.setCategory(file.getCategory());
        source.setStatus(status);
        return source;
    }

    private BatchSourceFile sourceFile(AiBatchItem item) {
        BatchSourceFile source = new BatchSourceFile();
        source.setFileId(item.getFileId());
        source.setFileName(item.getFileName());
        source.setCategory(item.getCategory());
        source.setStatus(item.getStatus());
        return source;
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

    /** updateById 会忽略 null 字段，current_file 需要显式置空 */
    private void clearCurrentFile(AiTask t) {
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, t.getId())
                .set(AiTask::getCurrentFile, null));
    }
}
