package com.zhanshuihua.meeting.minutes.service;

import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.dto.MinutesForm;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.service.TodoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MinutesService 发布与校验")
class MinutesServiceTest {

    private MeetingMinutesMapper minutesMapper;
    private MeetingService meetingService;
    private SysUserMapper userMapper;
    private MinutesService service;

    @BeforeEach
    void setUp() {
        minutesMapper = mock(MeetingMinutesMapper.class);
        meetingService = mock(MeetingService.class);
        userMapper = mock(SysUserMapper.class);
        service = new MinutesService(minutesMapper, meetingService,
                mock(NotifyService.class), mock(AuditService.class), userMapper,
                mock(TodoService.class));
    }

    @Test
    @DisplayName("已发布纪要不能再修改")
    void publishedMinutesCannotUpdate() {
        MeetingMinutes m = minutes("PUBLISHED", "原摘要");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.update(1L, form("新摘要"), 10L));

        assertTrue(ex.getMessage().contains("已发布"));
    }

    @Test
    @DisplayName("摘要超过 2000 字被拒绝")
    void summaryOverLimitRejected() {
        MeetingMinutes m = minutes("DRAFT", "原摘要");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.update(1L, form("字".repeat(2001)), 10L));

        assertTrue(ex.getMessage().contains("2000"));
    }

    @Test
    @DisplayName("空摘要不能发布")
    void emptySummaryCannotPublish() {
        MeetingMinutes m = minutes("DRAFT", "  ");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.publish(1L, 10L));

        assertTrue(ex.getMessage().contains("摘要为空"));
    }

    @Test
    @DisplayName("已发布纪要不能重复发布")
    void publishedMinutesCannotPublishAgain() {
        MeetingMinutes m = minutes("PUBLISHED", "摘要");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.publish(1L, 10L));

        assertTrue(ex.getMessage().contains("已发布"));
    }

    @Test
    @DisplayName("非创建人不能发布纪要")
    void nonCreatorCannotPublish() {
        MeetingMinutes m = minutes("DRAFT", "摘要");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(99L)).thenReturn(user(99L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.publish(1L, 99L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("组织者可以发布纪要")
    void organizerCanPublish() {
        MeetingMinutes m = minutes("DRAFT", "有效摘要");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(meetingService.participantUsers(1L)).thenReturn(List.of());
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.publish(1L, 10L);

        assertEquals("PUBLISHED", m.getConfirmStatus());
        verify(minutesMapper).updateById(m);
        verify(meetingService).markPublished(1L);
    }

    @Test
    @DisplayName("摘要恰好 2000 字可以通过")
    void summaryAtLimitAccepted() {
        MeetingMinutes m = minutes("DRAFT", "原摘要");
        when(minutesMapper.selectById(1L)).thenReturn(m);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.update(1L, form("字".repeat(2000)), 10L);

        assertEquals(2000, m.getSummary().length());
        verify(minutesMapper).updateById(m);
    }

    private MinutesForm form(String summary) {
        MinutesForm f = new MinutesForm();
        f.setSummary(summary);
        return f;
    }

    private MeetingMinutes minutes(String status, String summary) {
        MeetingMinutes m = new MeetingMinutes();
        m.setId(1L);
        m.setMeetingId(1L);
        m.setCreatedBy(10L);
        m.setConfirmStatus(status);
        m.setSummary(summary);
        return m;
    }

    private Meeting meeting(Long id, Long organizerId) {
        Meeting m = new Meeting();
        m.setId(id);
        m.setOrganizerId(organizerId);
        m.setStatus("FINISHED");
        return m;
    }

    private SysUser user(Long id, String role) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setRole(role);
        return u;
    }
}
