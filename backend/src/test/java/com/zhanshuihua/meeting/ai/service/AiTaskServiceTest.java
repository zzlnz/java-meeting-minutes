package com.zhanshuihua.meeting.ai.service;

import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("AiTaskService 任务查询")
class AiTaskServiceTest {

    private AiTaskMapper taskMapper;
    private AiTaskService service;

    @BeforeEach
    void setUp() {
        taskMapper = mock(AiTaskMapper.class);
        service = new AiTaskService(taskMapper, mock(MeetingService.class), mock(AiTaskRunner.class),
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
}
