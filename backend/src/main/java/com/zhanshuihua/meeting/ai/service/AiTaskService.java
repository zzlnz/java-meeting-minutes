package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.entity.AiTask;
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
        taskMapper.updateById(t);
        fileMapper.update(null, Wrappers.<MeetingFile>lambdaUpdate()
                .eq(MeetingFile::getTaskNo, t.getTaskNo())
                .set(MeetingFile::getParseStatus, "PARSING")
                .set(MeetingFile::getErrorMsg, null));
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
        vo.setStartedAt(t.getStartedAt());
        vo.setFinishedAt(t.getFinishedAt());
        return vo;
    }
}
