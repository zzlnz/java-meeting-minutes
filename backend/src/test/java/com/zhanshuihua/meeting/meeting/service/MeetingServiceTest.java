package com.zhanshuihua.meeting.meeting.service;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.meeting.mapper.MeetingParticipantMapper;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysDeptMapper;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MeetingService 状态机")
class MeetingServiceTest {

    private MeetingMapper meetingMapper;
    private MeetingMinutesMapper minutesMapper;
    private SysUserMapper userMapper;
    private NotifyService notifyService;
    private MeetingService service;

    @BeforeEach
    void setUp() {
        meetingMapper = mock(MeetingMapper.class);
        minutesMapper = mock(MeetingMinutesMapper.class);
        userMapper = mock(SysUserMapper.class);
        notifyService = mock(NotifyService.class);
        service = new MeetingService(meetingMapper, mock(MeetingParticipantMapper.class),
                minutesMapper, userMapper, mock(SysDeptMapper.class), notifyService);
    }

    @Test
    @DisplayName("组织者可以开始会议")
    void organizerCanStartMeeting() {
        Meeting meeting = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(meeting);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.changeStatus(1L, "ONGOING", 10L);

        assertEquals("ONGOING", meeting.getStatus());
        verify(meetingMapper).updateById(meeting);
    }

    @Test
    @DisplayName("结束会议写入实际结束时间")
    void finishingMeetingWritesEndTime() {
        Meeting meeting = meeting(1L, "ONGOING", 10L);
        meeting.setStartTime(LocalDateTime.now().minusHours(1));
        when(meetingMapper.selectById(1L)).thenReturn(meeting);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.changeStatus(1L, "FINISHED", 10L);

        assertEquals("FINISHED", meeting.getStatus());
        assertNotNull(meeting.getEndTime());
        verify(notifyService).send(eq(10L), eq("MEETING_FINISHED"), anyString(), anyString(),
                eq("MEETING"), eq(1L));
    }

    @Test
    @DisplayName("非组织者不能改会议状态")
    void nonOrganizerCannotChangeStatus() {
        Meeting meeting = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(meeting);
        when(userMapper.selectById(11L)).thenReturn(user(11L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ONGOING", 11L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("已发布会议不能继续流转")
    void publishedMeetingCannotTransition() {
        Meeting meeting = meeting(1L, "PUBLISHED", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(meeting);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ONGOING", 10L));

        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("状态不允许"));
    }

    @Test
    @DisplayName("缺少操作人时拒绝")
    void missingOperatorRejected() {
        Meeting meeting = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(meeting);

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ONGOING", null));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("转写回写不推进会议状态")
    void applyTranscriptKeepsStatus() {
        Meeting meeting = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(meeting);

        service.applyTranscript(1L, "会议全文", "ASR");

        assertEquals("DRAFT", meeting.getStatus());
        assertEquals("会议全文", meeting.getTranscript());
        verify(meetingMapper).updateById(meeting);
    }

    @Test
    @DisplayName("覆写转写全文会覆盖旧内容与来源且不改会议状态")
    void replaceTranscriptOverwritesExistingAndKeepsStatus() {
        Meeting meeting = meeting(1L, "FINISHED", 10L);
        meeting.setTranscript("旧文字稿内容");
        meeting.setTranscriptSource("MANUAL");
        when(meetingMapper.selectById(1L)).thenReturn(meeting);

        service.replaceTranscript(1L, "新语音转写全文", "ASR");

        assertEquals("FINISHED", meeting.getStatus());
        assertEquals("新语音转写全文", meeting.getTranscript());
        assertEquals("ASR", meeting.getTranscriptSource());
        verify(meetingMapper).updateById(meeting);
    }

    @Test
    @DisplayName("转写接口返回实际使用的转写模型并在文字稿覆盖时清空旧模型")
    void transcriptReturnsAndClearsAsrModel() {
        Meeting meeting = meeting(1L, "FINISHED", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(meeting);

        service.replaceTranscript(1L, "语音转写全文", "ASR", "腾讯云 ASR · 中英粤（16k_zh-PY）");
        assertEquals("腾讯云 ASR · 中英粤（16k_zh-PY）", meeting.getTranscriptModel());
        assertEquals("腾讯云 ASR · 中英粤（16k_zh-PY）", service.transcript(1L).get("asrModel"));

        service.replaceTranscript(1L, "人工文字稿覆盖", "MANUAL", null);
        assertEquals(null, meeting.getTranscriptModel());
        verify(meetingMapper).update(org.mockito.ArgumentMatchers.isNull(), any());
    }

    @Test
    @DisplayName("纪要待确认只允许从已结束进入")
    void markMinutesPendingOnlyFromFinished() {
        Meeting finished = meeting(1L, "FINISHED", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(finished);
        service.markMinutesPending(1L);
        assertEquals("MINUTES_PENDING", finished.getStatus());

        Meeting ongoing = meeting(2L, "ONGOING", 10L);
        when(meetingMapper.selectById(2L)).thenReturn(ongoing);
        service.markMinutesPending(2L);
        assertEquals("ONGOING", ongoing.getStatus());
    }

    @Test
    @DisplayName("结束会议时已有草稿纪要直接进入待确认")
    void finishingWithDraftMinutesEntersPending() {
        Meeting meeting = meeting(1L, "ONGOING", 10L);
        meeting.setStartTime(LocalDateTime.now().minusHours(1));
        when(meetingMapper.selectById(1L)).thenReturn(meeting);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));
        when(minutesMapper.selectCount(any())).thenReturn(1L);

        service.changeStatus(1L, "FINISHED", 10L);

        assertEquals("MINUTES_PENDING", meeting.getStatus());
        assertNotNull(meeting.getEndTime());
    }

    private Meeting meeting(Long id, String status, Long organizerId) {
        Meeting meeting = new Meeting();
        meeting.setId(id);
        meeting.setStatus(status);
        meeting.setOrganizerId(organizerId);
        return meeting;
    }

    private SysUser user(Long id, String role) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setRole(role);
        return user;
    }
}
