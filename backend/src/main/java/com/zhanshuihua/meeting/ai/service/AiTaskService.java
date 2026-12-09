package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.dto.BatchItemVO;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AiTaskService {

    private static final Set<String> RUNNING = Set.of(
            "QUEUED", "TRANSCRIBING", "SEGMENTING", "EXTRACTING", "MERGING", "NORMALIZING");

    private final AiTaskMapper taskMapper;
    private final MeetingService meetingService;
    private final AiTaskRunner runner;
    private final MeetingFileMapper fileMapper;
    private final AiBatchItemMapper batchItemMapper;
    private final AiProperties aiProperties;

    public AiTaskVO create(Long meetingId, Long operatorId) {
        meetingService.assertCanManage(meetingId, operatorId);
        Meeting meeting = meetingService.getMeeting(meetingId);
        if (!StringUtils.hasText(meeting.getAudioPath()) && !StringUtils.hasText(meeting.getTranscript())) {
            throw new BizException("请先上传录音或文字稿");
        }

        List<AiTask> running = taskMapper.selectList(Wrappers.<AiTask>lambdaQuery()
                .eq(AiTask::getBizType, "MEETING_MINUTES")
                .eq(AiTask::getBizId, meetingId)
                .in(AiTask::getStatus, RUNNING));
        if (!running.isEmpty()) {
            throw new BizException(409, "该会议已有生成任务在进行中");
        }

        AiTask task = new AiTask();
        task.setTaskNo(UUID.randomUUID().toString().replace("-", ""));
        task.setBizType("MEETING_MINUTES");
        task.setBizId(meetingId);
        task.setStatus("QUEUED");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setModel(aiProperties.getLlm().getModel());
        taskMapper.insert(task);

        trigger(task.getId());
        return toVO(task);
    }

    /**
     * 创建批量任务：一个批次任务 + 每个文件一条明细。
     * 批次串行执行，最终只产出一份统一纪要草稿。
     */
    public AiTaskVO createBatch(Long meetingId, List<MeetingFile> files) {
        meetingService.getMeeting(meetingId);
        if (files == null || files.isEmpty()) {
            throw new BizException("请选择要生成纪要的文件");
        }
        if (hasRunningTask(meetingId)) {
            throw new BizException(409, "该会议已有生成任务在进行中");
        }

        AiTask task = new AiTask();
        task.setTaskNo(UUID.randomUUID().toString().replace("-", ""));
        task.setBizType("MEETING_MINUTES");
        task.setBizId(meetingId);
        task.setStatus("QUEUED");
        task.setStage("QUEUED");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setModel(aiProperties.getLlm().getModel());
        task.setBatchTotal(files.size());
        task.setBatchSucceeded(0);
        task.setBatchFailed(0);
        task.setCurrentFile(files.get(0).getOriginalName());
        taskMapper.insert(task);

        for (MeetingFile file : files) {
            AiBatchItem item = new AiBatchItem();
            item.setBatchTaskNo(task.getTaskNo());
            item.setFileId(file.getId());
            item.setFileName(file.getOriginalName());
            item.setCategory(file.getCategory());
            item.setStatus("QUEUED");
            item.setProgress(0);
            batchItemMapper.insert(item);
        }
        trigger(task.getId());
        return toVO(task);
    }

    /** 当前会议是否有执行中的任务（批量或单文件） */
    public boolean hasRunningTask(Long meetingId) {
        if (meetingId == null) {
            return false;
        }
        Long count = taskMapper.selectCount(Wrappers.<AiTask>lambdaQuery()
                .eq(AiTask::getBizType, "MEETING_MINUTES")
                .eq(AiTask::getBizId, meetingId)
                .in(AiTask::getStatus, RUNNING));
        return count != null && count > 0;
    }

    /**
     * 异步执行必须等当前事务提交后再触发，否则工作线程读不到刚插入的任务。
     */
    private void trigger(Long taskId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runner.run(taskId);
                }
            });
        } else {
            runner.run(taskId);
        }
    }

    public AiTaskVO get(String taskNo) {
        return toVO(load(taskNo));
    }

    /**
     * 所有执行中的任务，供前端全局任务中心在页面刷新/切换后恢复。
     * 任务本身跑在服务端线程池里，不依赖浏览器页面是否停留。
     */
    public List<AiTaskVO> running() {
        List<AiTask> tasks = taskMapper.selectList(Wrappers.<AiTask>lambdaQuery()
                .in(AiTask::getStatus, RUNNING)
                .orderByAsc(AiTask::getId));
        List<AiTaskVO> result = new ArrayList<>(tasks.size());
        for (AiTask task : tasks) {
            AiTaskVO vo = toVO(task);
            try {
                vo.setMeetingTitle(meetingService.getMeeting(task.getBizId()).getTitle());
            } catch (BizException ignored) {
                // 会议已被删除时仍展示任务，标题留空由前端兜底
            }
            result.add(vo);
        }
        return result;
    }

    /** 会议最近一次 AI 任务，用于刷新页面后恢复进度；没有任务时返回 null。 */
    public AiTaskVO latest(Long meetingId) {
        AiTask task = taskMapper.selectOne(Wrappers.<AiTask>lambdaQuery()
                .eq(AiTask::getBizType, "MEETING_MINUTES")
                .eq(AiTask::getBizId, meetingId)
                .orderByDesc(AiTask::getId)
                .last("LIMIT 1"));
        return task == null ? null : toVO(task);
    }

    public AiTaskVO retry(String taskNo, Long operatorId) {
        AiTask task = load(taskNo);
        meetingService.assertCanManage(task.getBizId(), operatorId);
        if (!"FAILED".equals(task.getStatus())) {
            throw new BizException("只有失败的任务可以重试");
        }
        task.setStatus("QUEUED");
        task.setStage(null);
        task.setProgress(0);
        task.setErrorMsg(null);
        task.setRetryCount(task.getRetryCount() == null ? 1 : task.getRetryCount() + 1);
        task.setFinishedAt(null);
        task.setCurrentFile(null);
        task.setBatchSucceeded(0);
        task.setBatchFailed(0);
        task.setAsrCostMs(null);
        task.setLlmCostMs(null);
        task.setAsrModel(null);
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, task.getId())
                .set(AiTask::getStatus, "QUEUED")
                .set(AiTask::getStage, null)
                .set(AiTask::getProgress, 0)
                .set(AiTask::getErrorMsg, null)
                .set(AiTask::getRetryCount, task.getRetryCount())
                .set(AiTask::getFinishedAt, null)
                .set(AiTask::getCurrentFile, null)
                .set(AiTask::getBatchSucceeded, 0)
                .set(AiTask::getBatchFailed, 0)
                .set(AiTask::getAsrCostMs, null)
                .set(AiTask::getLlmCostMs, null)
                .set(AiTask::getAsrModel, null));
        if (task.getBatchTotal() != null && task.getBatchTotal() > 0) {
            batchItemMapper.update(null, Wrappers.<AiBatchItem>lambdaUpdate()
                    .eq(AiBatchItem::getBatchTaskNo, task.getTaskNo())
                    .set(AiBatchItem::getStatus, "QUEUED")
                    .set(AiBatchItem::getProgress, 0)
                    .set(AiBatchItem::getStage, null)
                    .set(AiBatchItem::getErrorMsg, null)
                    .set(AiBatchItem::getExtractJson, null));
            fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                    .eq(MeetingFile::getTaskNo, task.getTaskNo())
                    .set(MeetingFile::getParseStatus, "QUEUED")
                    .set(MeetingFile::getErrorMsg, null));
        } else {
            fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                    .eq(MeetingFile::getTaskNo, task.getTaskNo())
                    .set(MeetingFile::getParseStatus, "QUEUED")
                    .set(MeetingFile::getErrorMsg, null));
        }
        trigger(task.getId());
        return toVO(task);
    }

    public AiTaskVO cancel(String taskNo, Long operatorId) {
        AiTask task = load(taskNo);
        meetingService.assertCanManage(task.getBizId(), operatorId);
        if (!RUNNING.contains(task.getStatus())) {
            throw new BizException("当前任务未在运行中，无需终止");
        }
        String msg = "任务已手动终止，可点击重试或重新整理";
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

        runner.cancel(task.getTaskNo());
        return toVO(task);
    }

    private AiTask load(String taskNo) {
        AiTask task = taskMapper.selectOne(Wrappers.<AiTask>lambdaQuery().eq(AiTask::getTaskNo, taskNo));
        if (task == null) {
            throw new BizException(404, "任务不存在");
        }
        return task;
    }

    private AiTaskVO toVO(AiTask task) {
        AiTaskVO vo = new AiTaskVO();
        vo.setTaskNo(task.getTaskNo());
        vo.setMeetingId(task.getBizId());
        vo.setStatus(task.getStatus());
        vo.setStage(task.getStage());
        vo.setProgress(task.getProgress());
        vo.setErrorMsg(task.getErrorMsg());
        vo.setModel(task.getModel());
        vo.setAsrModel(task.getAsrModel());
        vo.setProvider(aiProperties.getLlm().getProvider());
        vo.setCostMs(task.getCostMs());
        vo.setAsrCostMs(task.getAsrCostMs());
        vo.setLlmCostMs(task.getLlmCostMs());
        vo.setBatchTotal(task.getBatchTotal() == null ? 0 : task.getBatchTotal());
        vo.setBatchSucceeded(task.getBatchSucceeded() == null ? 0 : task.getBatchSucceeded());
        vo.setBatchFailed(task.getBatchFailed() == null ? 0 : task.getBatchFailed());
        vo.setCurrentFile(task.getCurrentFile());
        if (vo.getBatchTotal() > 0) {
            List<AiBatchItem> items = batchItemMapper.selectList(Wrappers.<AiBatchItem>lambdaQuery()
                    .eq(AiBatchItem::getBatchTaskNo, task.getTaskNo())
                    .orderByAsc(AiBatchItem::getId));
            vo.setItems(items.stream().map(item -> {
                BatchItemVO iv = new BatchItemVO();
                iv.setFileId(item.getFileId());
                iv.setFileName(item.getFileName());
                iv.setCategory(item.getCategory());
                iv.setStatus(item.getStatus());
                iv.setStage(item.getStage());
                iv.setProgress(item.getProgress());
                iv.setErrorMsg(item.getErrorMsg());
                return iv;
            }).toList());
        }
        vo.setStartedAt(task.getStartedAt());
        vo.setFinishedAt(task.getFinishedAt());
        return vo;
    }
}
