package com.zhanshuihua.meeting.ai.job;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 解析任务兜底：进程被杀或模型调用悬挂时，避免任务永远停在运行中。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiTaskScheduler {

    private static final Set<String> RUNNING = Set.of(
            "QUEUED", "TRANSCRIBING", "SEGMENTING", "EXTRACTING", "MERGING", "NORMALIZING");
    private static final int TIMEOUT_MINUTES = 30;

    private final AiTaskMapper taskMapper;
    private final MeetingFileMapper fileMapper;

    @Scheduled(cron = "0 */5 * * * ?")
    public void reclaimStuckTasks() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(TIMEOUT_MINUTES);
        List<AiTask> stuck = taskMapper.selectList(Wrappers.<AiTask>lambdaQuery()
                .in(AiTask::getStatus, RUNNING)
                .isNotNull(AiTask::getStartedAt)
                .lt(AiTask::getStartedAt, deadline));
        for (AiTask t : stuck) {
            String msg = "任务超时（超过 " + TIMEOUT_MINUTES + " 分钟未完成），请重试";
            t.setStatus("FAILED");
            t.setErrorMsg(msg);
            t.setFinishedAt(LocalDateTime.now());
            taskMapper.updateById(t);
            fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                    .eq(MeetingFile::getTaskNo, t.getTaskNo())
                    .set(MeetingFile::getParseStatus, "FAILED")
                    .set(MeetingFile::getErrorMsg, msg));
            log.warn("回收超时 AI 任务 taskNo={} startedAt={}", t.getTaskNo(), t.getStartedAt());
        }
    }
}
