package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("AiTaskService 任务查询")
class AiTaskServiceTest {

    private AiTaskMapper taskMapper;
    private AiBatchItemMapper batchItemMapper;
    private MeetingService meetingService;
    private AiTaskRunner taskRunner;
    private MeetingFileMapper fileMapper;
    private AiTaskService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AiTask.class);
        TableInfoHelper.initTableInfo(assistant, AiBatchItem.class);
        TableInfoHelper.initTableInfo(assistant, MeetingFile.class);
    }

    @BeforeEach
    void setUp() {
        taskMapper = mock(AiTaskMapper.class);
        batchItemMapper = mock(AiBatchItemMapper.class);
        meetingService = mock(MeetingService.class);
        taskRunner = mock(AiTaskRunner.class);
        fileMapper = mock(MeetingFileMapper.class);
        service = new AiTaskService(taskMapper, meetingService, taskRunner,
                fileMapper, batchItemMapper, new AiProperties());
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
        AiTask task = new AiTask();
        task.setId(9L);
        task.setTaskNo("abc123");
        task.setBizType("MEETING_MINUTES");
        task.setBizId(1L);
        task.setStatus("SUCCESS");
        when(taskMapper.selectOne(any())).thenReturn(task);

        var vo = service.latest(1L);

        assertNotNull(vo);
        assertEquals("abc123", vo.getTaskNo());
        assertEquals(1L, vo.getMeetingId());
    }

    @Test
    @DisplayName("没有录音和文字稿时拒绝创建任务")
    void createWithoutInputRejected() {
        Meeting meeting = new Meeting();
        meeting.setId(1L);
        when(meetingService.getMeeting(1L)).thenReturn(meeting);

        BizException ex = assertThrows(BizException.class, () -> service.create(1L, 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("已有运行中任务时拒绝重复创建")
    void createWithRunningTaskRejected() {
        Meeting meeting = new Meeting();
        meeting.setId(1L);
        meeting.setTranscript("已有文字稿");
        when(meetingService.getMeeting(1L)).thenReturn(meeting);
        AiTask running = new AiTask();
        running.setStatus("QUEUED");
        when(taskMapper.selectList(any())).thenReturn(List.of(running));

        BizException ex = assertThrows(BizException.class, () -> service.create(1L, 1L));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("非失败任务不能重试")
    void retryNonFailedRejected() {
        AiTask task = new AiTask();
        task.setTaskNo("t1");
        task.setStatus("SUCCESS");
        when(taskMapper.selectOne(any())).thenReturn(task);

        BizException ex = assertThrows(BizException.class, () -> service.retry("t1", 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("running 返回执行中任务并带会议标题")
    void runningReturnsActiveTasksWithMeetingTitle() {
        AiTask task = new AiTask();
        task.setTaskNo("run-1");
        task.setBizId(1L);
        task.setStatus("EXTRACTING");
        task.setProgress(40);
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        Meeting meeting = new Meeting();
        meeting.setId(1L);
        meeting.setTitle("登录模块评审会");
        when(meetingService.getMeeting(1L)).thenReturn(meeting);

        var list = service.running();

        assertEquals(1, list.size());
        assertEquals("run-1", list.get(0).getTaskNo());
        assertEquals("登录模块评审会", list.get(0).getMeetingTitle());
    }

    @Test
    @DisplayName("批量任务返回每个文件的进度明细")
    void createBatchReturnsBatchItems() {
        Meeting meeting = new Meeting();
        meeting.setId(1L);
        when(meetingService.getMeeting(1L)).thenReturn(meeting);
        when(taskMapper.selectCount(any())).thenReturn(0L);
        AiBatchItem first = new AiBatchItem();
        first.setFileId(10L);
        first.setFileName("a.txt");
        first.setCategory("TEXT");
        first.setStatus("QUEUED");
        first.setProgress(0);
        AiBatchItem second = new AiBatchItem();
        second.setFileId(11L);
        second.setFileName("b.txt");
        second.setCategory("TEXT");
        second.setStatus("QUEUED");
        second.setProgress(0);
        when(batchItemMapper.selectList(any())).thenReturn(List.of(first, second));

        MeetingFile f1 = new MeetingFile();
        f1.setId(10L);
        f1.setOriginalName("a.txt");
        f1.setCategory("TEXT");
        MeetingFile f2 = new MeetingFile();
        f2.setId(11L);
        f2.setOriginalName("b.txt");
        f2.setCategory("TEXT");

        var vo = service.createBatch(1L, List.of(f1, f2));

        assertEquals(2, vo.getBatchTotal());
        assertEquals(2, vo.getItems().size());
        assertEquals("a.txt", vo.getItems().get(0).getFileName());
    }

    @Test
    @DisplayName("已有运行中任务时拒绝创建批次")
    void createBatchRejectsRunningTask() {
        Meeting meeting = new Meeting();
        meeting.setId(1L);
        when(meetingService.getMeeting(1L)).thenReturn(meeting);
        when(taskMapper.selectCount(any())).thenReturn(1L);
        MeetingFile file = new MeetingFile();
        file.setId(10L);
        file.setOriginalName("a.txt");
        file.setCategory("TEXT");

        BizException ex = assertThrows(BizException.class,
                () -> service.createBatch(1L, List.of(file)));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("运行中任务可手动终止并中断工作线程")
    void cancelRunningTaskMarksFailedAndCancelsRunner() {
        AiTask task = new AiTask();
        task.setId(5L);
        task.setTaskNo("t-run");
        task.setBizId(26L);
        task.setStatus("TRANSCRIBING");
        task.setProgress(8);
        when(taskMapper.selectOne(any())).thenReturn(task);

        var vo = service.cancel("t-run", 1L);

        assertEquals("FAILED", vo.getStatus());
        assertNotNull(vo.getErrorMsg());
        verify(taskMapper).update(any(), any());
        verify(fileMapper).update(any(), any());
        verify(taskRunner).cancel("t-run");
    }

    @Test
    @DisplayName("非运行中任务拒绝终止")
    void cancelNonRunningTaskRejected() {
        AiTask task = new AiTask();
        task.setId(6L);
        task.setTaskNo("t-done");
        task.setBizId(26L);
        task.setStatus("SUCCESS");
        when(taskMapper.selectOne(any())).thenReturn(task);

        BizException ex = assertThrows(BizException.class, () -> service.cancel("t-done", 1L));

        assertEquals(400, ex.getCode());
    }
}
