package com.zhanshuihua.meeting.ai.service;

import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("AiTaskService 任务查询")
class AiTaskServiceTest {

    private AiTaskMapper taskMapper;
    private MeetingService meetingService;
    private AiTaskService service;

    @BeforeEach
    void setUp() {
        taskMapper = mock(AiTaskMapper.class);
        meetingService = mock(MeetingService.class);
        service = new AiTaskService(taskMapper, meetingService, mock(AiTaskRunner.class),
                mock(MeetingFileMapper.class));
    }

    @Test
    @DisplayName("没有任务时 latest 返回 null")
    void latestReturnsNullWhenAbsent() {
        when(taskMapper.selectOne(any())).thenReturn(null);

        assertNull(service.latest(1L));
    }

    @Test
    @DisplayName("有任务时返回最近一条")
    void latestReturnsLatestTask() {
        AiTask t = new AiTask();
        t.setId(9L);
        t.setTaskNo("abc123");
        t.setBizType("MEETING_MINUTES");
        t.setBizId(1L);
        t.setStatus("SUCCESS");
        when(taskMapper.selectOne(any())).thenReturn(t);

        var vo = service.latest(1L);

        assertNotNull(vo);
        assertEquals("abc123", vo.getTaskNo());
        assertEquals(1L, vo.getMeetingId());
    }

    @Test
    @DisplayName("没有录音和文字稿时拒绝创建任务")
    void createWithoutInputRejected() {
        Meeting m = new Meeting();
        m.setId(1L);
        when(meetingService.getMeeting(1L)).thenReturn(m);

        BizException ex = assertThrows(BizException.class, () -> service.create(1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("已有运行中任务时拒绝重复创建")
    void createWithRunningTaskRejected() {
        Meeting m = new Meeting();
        m.setId(1L);
        m.setTranscript("已有文字稿");
        when(meetingService.getMeeting(1L)).thenReturn(m);
        AiTask running = new AiTask();
        running.setStatus("QUEUED");
        when(taskMapper.selectList(any())).thenReturn(List.of(running));

        BizException ex = assertThrows(BizException.class, () -> service.create(1L));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("非失败任务不能重试")
    void retryNonFailedRejected() {
        AiTask t = new AiTask();
        t.setTaskNo("t1");
        t.setStatus("SUCCESS");
        when(taskMapper.selectOne(any())).thenReturn(t);

        BizException ex = assertThrows(BizException.class, () -> service.retry("t1"));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("running 返回执行中任务并带会议标题")
    void runningReturnsActiveTasksWithMeetingTitle() {
        AiTask t = new AiTask();
        t.setTaskNo("run-1");
        t.setBizId(1L);
        t.setStatus("EXTRACTING");
        t.setProgress(40);
        when(taskMapper.selectList(any())).thenReturn(List.of(t));
        Meeting m = new Meeting();
        m.setId(1L);
        m.setTitle("登录模块评审会");
        when(meetingService.getMeeting(1L)).thenReturn(m);

        var list = service.running();

        assertEquals(1, list.size());
        assertEquals("run-1", list.get(0).getTaskNo());
        assertEquals("登录模块评审会", list.get(0).getMeetingTitle());
    }
}
