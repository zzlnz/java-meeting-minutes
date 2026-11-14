package com.zhanshuihua.meeting.meeting.service;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.meeting.mapper.MeetingParticipantMapper;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MeetingService 状态机")
class MeetingServiceTest {

    private MeetingMapper meetingMapper;
    private SysUserMapper userMapper;
    private MeetingService service;

    @BeforeEach
    void setUp() {
        meetingMapper = mock(MeetingMapper.class);
        userMapper = mock(SysUserMapper.class);
        service = new MeetingService(meetingMapper, mock(MeetingParticipantMapper.class),
                userMapper, mock(SysDeptMapper.class));
    }

    @Test
    @DisplayName("组织者可以开始会议")
    void organizerCanStartMeeting() {
        Meeting m = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(m);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.changeStatus(1L, "ONGOING", 10L);

        assertEquals("ONGOING", m.getStatus());
        verify(meetingMapper).updateById(m);
    }

    @Test
    @DisplayName("结束会议写入实际结束时间")
    void finishingMeetingWritesEndTime() {
        Meeting m = meeting(1L, "ONGOING", 10L);
        m.setStartTime(LocalDateTime.now().minusHours(1));
        when(meetingMapper.selectById(1L)).thenReturn(m);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        service.changeStatus(1L, "FINISHED", 10L);

        assertEquals("FINISHED", m.getStatus());
        assertNotNull(m.getEndTime());
    }

    @Test
    @DisplayName("非组织者不能改会议状态")
    void nonOrganizerCannotChangeStatus() {
        Meeting m = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(m);
        when(userMapper.selectById(11L)).thenReturn(user(11L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ONGOING", 11L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("已发布会议不能继续流转")
    void publishedMeetingCannotTransition() {
        Meeting m = meeting(1L, "PUBLISHED", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(m);
        when(userMapper.selectById(10L)).thenReturn(user(10L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ONGOING", 10L));

        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("状态不允许"));
    }

    @Test
    @DisplayName("缺少操作人时拒绝")
    void missingOperatorRejected() {
        Meeting m = meeting(1L, "DRAFT", 10L);
        when(meetingMapper.selectById(1L)).thenReturn(m);

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ONGOING", null));

        assertEquals(400, ex.getCode());
    }

    private Meeting meeting(Long id, String status, Long organizerId) {
        Meeting m = new Meeting();
        m.setId(id);
        m.setStatus(status);
        m.setOrganizerId(organizerId);
        return m;
    }

    private SysUser user(Long id, String role) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setRole(role);
        return u;
    }
}
