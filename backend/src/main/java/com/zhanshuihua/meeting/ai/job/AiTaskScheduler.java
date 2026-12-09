package com.zhanshuihua.meeting.ai.job;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 解析任务兜底：进程被杀或模型调用悬挂时，避免任务永远停在运行中。
 * 以 updated_at 作为心跳，批量任务每处理一个文件/每一步都会续期。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiTaskScheduler {

    private static final Set<String> RUNNING = Set.of(
            "QUEUED", "TRANSCRIBING", "SEGMENTING", "EXTRACTING", "MERGING", "NORMALIZING");
    private static final int TIMEOUT_MINUTES = 30;

    private final AiTaskMapper taskMapper;
    private final AiBatchItemMapper batchItemMapper;
    private final MeetingFileMapper fileMapper;

    /**
     * 服务启动时立即回收上次进程遗留的“运行中”僵尸任务。
     * 因异步线程只存在于原 JVM 内存中，进程重启后这些任务不可能继续完成，必须及时置为 FAILED 释放锁死状态。
     */
    @Order(100)
    @EventListener(ApplicationReadyEvent.class)
    public void reclaimInterruptedTasksOnStartup() {
        List<AiTask> orphans = taskMapper.selectList(Wrappers.<AiTask>lambdaQuery()
                .in(AiTask::getStatus, RUNNING));
        if (orphans.isEmpty()) {
            return;
        }
        String msg = "服务已重启，上次任务已中断，请点击重试或重新整理";
        for (AiTask task : orphans) {
            String prevStatus = task.getStatus();
            markTaskFailed(task, msg);
            log.warn("启动回收遗留中断 AI 任务 taskNo={} meetingId={} lastStatus={}",
                    task.getTaskNo(), task.getBizId(), prevStatus);
        }
    }

    @Scheduled(cron = "0 */5 * * * ?")
    public void reclaimStuckTasks() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(TIMEOUT_MINUTES);
        List<AiTask> stuck = taskMapper.selectList(Wrappers.<AiTask>lambdaQuery()
                .in(AiTask::getStatus, RUNNING)
                .isNotNull(AiTask::getUpdatedAt)
                .lt(AiTask::getUpdatedAt, deadline));
        for (AiTask task : stuck) {
            String msg = "任务超时（超过 " + TIMEOUT_MINUTES + " 分钟无进展），请重试";
            markTaskFailed(task, msg);
            log.warn("回收超时 AI 任务 taskNo={} updatedAt={}", task.getTaskNo(), task.getUpdatedAt());
        }
    }

    private void markTaskFailed(AiTask task, String msg) {
        LocalDateTime now = LocalDateTime.now();
        task.setStatus("FAILED");
        task.setErrorMsg(msg);
        task.setFinishedAt(now);
        task.setCurrentFile(null);
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, task.getId())
                .set(AiTask::getStatus, "FAILED")
                .set(AiTask::getErrorMsg, msg)
                .set(AiTask::getFinishedAt, now)
                .set(AiTask::getCurrentFile, null));

        if (task.getBatchTotal() != null && task.getBatchTotal() > 0) {
            List<AiBatchItem> items = batchItemMapper.selectList(Wrappers.<AiBatchItem>lambdaQuery()
                    .eq(AiBatchItem::getBatchTaskNo, task.getTaskNo()));
            for (AiBatchItem item : items) {
                if ("SUCCESS".equals(item.getStatus())) {
                    continue;
                }
                item.setStatus("FAILED");
                item.setStage("FAILED");
                item.setErrorMsg(msg);
                batchItemMapper.updateById(item);
                fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                        .eq(MeetingFile::getId, item.getFileId())
                        .set(MeetingFile::getParseStatus, "FAILED")
                        .set(MeetingFile::getErrorMsg, msg));
            }
        } else {
            fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                    .eq(MeetingFile::getTaskNo, task.getTaskNo())
                    .set(MeetingFile::getParseStatus, "FAILED")
                    .set(MeetingFile::getErrorMsg, msg));
        }
    }
}
