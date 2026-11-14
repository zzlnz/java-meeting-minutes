package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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

    public AiTaskVO create(Long meetingId) {
        Meeting m = meetingService.getMeeting(meetingId);
        if (!StringUtils.hasText(m.getAudioPath()) && !StringUtils.hasText(m.getTranscript())) {
            throw new BizException("请先上传录音或文字稿");
        }

        List<AiTask> running = taskMapper.selectList(Wrappers.<AiTask>lambdaQuery()
                .eq(AiTask::getBizType, "MEETING_MINUTES")
                .eq(AiTask::getBizId, meetingId)
                .in(AiTask::getStatus, RUNNING));
        if (!running.isEmpty()) {
            throw new BizException(409, "该会议已有生成任务在进行中");
        }

        AiTask t = new AiTask();
        t.setTaskNo(UUID.randomUUID().toString().replace("-", ""));
        t.setBizType("MEETING_MINUTES");
        t.setBizId(meetingId);
        t.setStatus("QUEUED");
        t.setProgress(0);
        t.setRetryCount(0);
        t.setModel("qwen3.5:9b");
        taskMapper.insert(t);

        trigger(t.getId());
        return toVO(t);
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

        AiTask t = new AiTask();
        t.setTaskNo(UUID.randomUUID().toString().replace("-", ""));
        t.setBizType("MEETING_MINUTES");
        t.setBizId(meetingId);
        t.setStatus("QUEUED");
        t.setStage("QUEUED");
        t.setProgress(0);
        t.setRetryCount(0);
        t.setModel("qwen3.5:9b");
        t.setBatchTotal(files.size());
        t.setBatchSucceeded(0);
        t.setBatchFailed(0);
        t.setCurrentFile(files.get(0).getOriginalName());
        taskMapper.insert(t);

        for (MeetingFile f : files) {
            AiBatchItem item = new AiBatchItem();
            item.setBatchTaskNo(t.getTaskNo());
            item.setFileId(f.getId());
            item.setFileName(f.getOriginalName());
            item.setCategory(f.getCategory());
            item.setStatus("QUEUED");
            item.setProgress(0);
            batchItemMapper.insert(item);
        }
        trigger(t.getId());
        return toVO(t);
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
        for (AiTask t : tasks) {
            AiTaskVO vo = toVO(t);
            try {
                vo.setMeetingTitle(meetingService.getMeeting(t.getBizId()).getTitle());
            } catch (BizException ignored) {
                // 会议已被删除时仍展示任务，标题留空由前端兜底
            }
            result.add(vo);
        }
        return result;
    }

    /** 会议最近一次 AI 任务，用于刷新页面后恢复进度；没有任务时返回 null。 */
    public AiTaskVO latest(Long meetingId) {
        AiTask t = taskMapper.selectOne(Wrappers.<AiTask>lambdaQuery()
                .eq(AiTask::getBizType, "MEETING_MINUTES")
                .eq(AiTask::getBizId, meetingId)
                .orderByDesc(AiTask::getId)
                .last("LIMIT 1"));
        return t == null ? null : toVO(t);
    }

    public AiTaskVO retry(String taskNo) {
        AiTask t = load(taskNo);
        if (!"FAILED".equals(t.getStatus())) {
            throw new BizException("只有失败的任务可以重试");
        }
        t.setStatus("QUEUED");
        t.setStage(null);
        t.setProgress(0);
        t.setErrorMsg(null);
        t.setRetryCount(t.getRetryCount() == null ? 1 : t.getRetryCount() + 1);
        t.setFinishedAt(null);
        t.setCurrentFile(null);
        t.setBatchSucceeded(0);
        t.setBatchFailed(0);
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, t.getId())
                .set(AiTask::getStatus, "QUEUED")
                .set(AiTask::getStage, null)
                .set(AiTask::getProgress, 0)
                .set(AiTask::getErrorMsg, null)
                .set(AiTask::getRetryCount, t.getRetryCount())
                .set(AiTask::getFinishedAt, null)
                .set(AiTask::getCurrentFile, null)
                .set(AiTask::getBatchSucceeded, 0)
                .set(AiTask::getBatchFailed, 0));
        if (t.getBatchTotal() != null && t.getBatchTotal() > 0) {
            batchItemMapper.update(null, Wrappers.<AiBatchItem>lambdaUpdate()
                    .eq(AiBatchItem::getBatchTaskNo, t.getTaskNo())
                    .set(AiBatchItem::getStatus, "QUEUED")
                    .set(AiBatchItem::getProgress, 0)
                    .set(AiBatchItem::getStage, null)
                    .set(AiBatchItem::getErrorMsg, null)
                    .set(AiBatchItem::getExtractJson, null));
            fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                    .eq(MeetingFile::getTaskNo, t.getTaskNo())
                    .set(MeetingFile::getParseStatus, "QUEUED")
                    .set(MeetingFile::getErrorMsg, null));
        } else {
            fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                    .eq(MeetingFile::getTaskNo, t.getTaskNo())
                    .set(MeetingFile::getParseStatus, "QUEUED")
                    .set(MeetingFile::getErrorMsg, null));
        }
        trigger(t.getId());
        return toVO(t);
    }

    private AiTask load(String taskNo) {
        AiTask t = taskMapper.selectOne(Wrappers.<AiTask>lambdaQuery().eq(AiTask::getTaskNo, taskNo));
        if (t == null) {
            throw new BizException(404, "任务不存在");
        }
        return t;
    }

    private AiTaskVO toVO(AiTask t) {
        AiTaskVO vo = new AiTaskVO();
        vo.setTaskNo(t.getTaskNo());
        vo.setMeetingId(t.getBizId());
        vo.setStatus(t.getStatus());
        vo.setStage(t.getStage());
        vo.setProgress(t.getProgress());
        vo.setErrorMsg(t.getErrorMsg());
        vo.setCostMs(t.getCostMs());
        vo.setBatchTotal(t.getBatchTotal() == null ? 0 : t.getBatchTotal());
        vo.setBatchSucceeded(t.getBatchSucceeded() == null ? 0 : t.getBatchSucceeded());
        vo.setBatchFailed(t.getBatchFailed() == null ? 0 : t.getBatchFailed());
        vo.setCurrentFile(t.getCurrentFile());
        if (vo.getBatchTotal() > 0) {
            List<AiBatchItem> items = batchItemMapper.selectList(Wrappers.<AiBatchItem>lambdaQuery()
                    .eq(AiBatchItem::getBatchTaskNo, t.getTaskNo())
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
        vo.setStartedAt(t.getStartedAt());
        vo.setFinishedAt(t.getFinishedAt());
        return vo;
    }
}
