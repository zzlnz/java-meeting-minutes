package com.zhanshuihua.meeting.minutes.service;

import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
        MeetingMinutes minutes = minutes("PUBLISHED", "原摘要");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.update(1L, form("新摘要"), 10L));

        assertTrue(ex.getMessage().contains("已发布"));
    }

    @Test
    @DisplayName("摘要超过 2000 字被拒绝")
    void summaryOverLimitRejected() {
        MeetingMinutes minutes = minutes("DRAFT", "原摘要");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.update(1L, form("字".repeat(2001)), 10L));

        assertTrue(ex.getMessage().contains("2000"));
    }

    @Test
    @DisplayName("空摘要不能发布")
    void emptySummaryCannotPublish() {
        MeetingMinutes minutes = minutes("DRAFT", "  ");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.publish(1L, 10L));

        assertTrue(ex.getMessage().contains("摘要为空"));
    }

    @Test
    @DisplayName("已发布纪要不能重复发布")
    void publishedMinutesCannotPublishAgain() {
        MeetingMinutes minutes = minutes("PUBLISHED", "摘要");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.publish(1L, 10L));

        assertTrue(ex.getMessage().contains("已发布"));
    }

    @Test
    @DisplayName("非创建人不能发布纪要")
    void nonCreatorCannotPublish() {
        MeetingMinutes minutes = minutes("DRAFT", "摘要");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(99L)).thenReturn(user(99L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.publish(1L, 99L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("组织者可以发布纪要")
    void organizerCanPublish() {
        MeetingMinutes minutes = minutes("DRAFT", "有效摘要");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(meetingService.participantUsers(1L)).thenReturn(List.of());
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.publish(1L, 10L);

        assertEquals("PUBLISHED", minutes.getConfirmStatus());
        verify(minutesMapper).updateById(minutes);
        verify(meetingService).markPublished(1L);
    }

    @Test
    @DisplayName("摘要恰好 2000 字可以通过")
    void summaryAtLimitAccepted() {
        MeetingMinutes minutes = minutes("DRAFT", "原摘要");
        when(minutesMapper.selectById(1L)).thenReturn(minutes);
        when(meetingService.getMeeting(1L)).thenReturn(meeting(1L, 10L));
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.update(1L, form("字".repeat(2000)), 10L);

        assertEquals(2000, minutes.getSummary().length());
        verify(minutesMapper).updateById(minutes);
    }

    private MinutesForm form(String summary) {
        MinutesForm f = new MinutesForm();
        f.setSummary(summary);
        return f;
    }

    @Test
    @DisplayName("已有 AI 草稿时原地更新，不新建版本")
    void saveAiDraftReusesExistingDraft() {
        MeetingMinutes existing = aiMinutes("DRAFT", 3);
        when(minutesMapper.selectList(any())).thenReturn(List.of(existing));

        Long id = service.saveAiDraft(1L, normalized("新摘要"), 99L);

        assertEquals(1L, id);
        assertEquals(3, existing.getVersion());
        assertEquals("新摘要", existing.getSummary());
        verify(minutesMapper).updateById(existing);
        verify(minutesMapper, never()).insert(any(MeetingMinutes.class));
    }

    @Test
    @DisplayName("AI 纪要已发布时新建版本，不覆盖")
    void saveAiDraftDoesNotOverwritePublished() {
        when(minutesMapper.selectList(any())).thenReturn(List.of(aiMinutes("PUBLISHED", 2)));

        service.saveAiDraft(1L, normalized("新摘要"), 99L);

        verify(minutesMapper).insert(any(MeetingMinutes.class));
        verify(minutesMapper, never()).updateById(any(MeetingMinutes.class));
    }

    @Test
    @DisplayName("人工草稿不被 AI 覆盖")
    void saveAiDraftDoesNotOverwriteManualDraft() {
        MeetingMinutes manual = minutes("DRAFT", "人工摘要");
        manual.setSource("MANUAL");
        manual.setVersion(1);
        when(minutesMapper.selectList(any())).thenReturn(List.of(manual));

        service.saveAiDraft(1L, normalized("AI 摘要"), 99L);

        verify(minutesMapper).insert(any(MeetingMinutes.class));
        verify(minutesMapper, never()).updateById(any(MeetingMinutes.class));
    }

    private MeetingMinutes aiMinutes(String confirmStatus, int version) {
        MeetingMinutes minutes = minutes(confirmStatus, "旧摘要");
        minutes.setSource("AI");
        minutes.setVersion(version);
        return minutes;
    }

    private NormalizedMinutes normalized(String summary) {
        NormalizedMinutes normalized = new NormalizedMinutes();
        normalized.setSummary(summary);
        normalized.setTopics(List.of());
        normalized.setDecisions(List.of());
        normalized.setTodos(List.of());
        return normalized;
    }

    private MeetingMinutes minutes(String status, String summary) {
        MeetingMinutes minutes = new MeetingMinutes();
        minutes.setId(1L);
        minutes.setMeetingId(1L);
        minutes.setCreatedBy(10L);
        minutes.setConfirmStatus(status);
        minutes.setSummary(summary);
        return minutes;
    }

    private Meeting meeting(Long id, Long organizerId) {
        Meeting meeting = new Meeting();
        meeting.setId(id);
        meeting.setOrganizerId(organizerId);
        meeting.setStatus("FINISHED");
        return meeting;
    }

    private SysUser user(Long id, String role) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setRole(role);
        return user;
    }
}
