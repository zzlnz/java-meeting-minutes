package com.zhanshuihua.meeting.file.service;

import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("FileService 文件解析")
class FileServiceTest {

    private MeetingFileMapper fileMapper;
    private MeetingMapper meetingMapper;
    private MeetingService meetingService;
    private AiTaskService aiTaskService;
    private SysUserMapper userMapper;
    private FileService service;

    @BeforeEach
    void setUp() {
        fileMapper = mock(MeetingFileMapper.class);
        meetingMapper = mock(MeetingMapper.class);
        meetingService = mock(MeetingService.class);
        aiTaskService = mock(AiTaskService.class);
        userMapper = mock(SysUserMapper.class);
        service = new FileService(fileMapper, meetingMapper, meetingService,
                aiTaskService, userMapper, mock(AuditService.class));
    }

    @Test
    @DisplayName("解析音频时同步会议录音并创建任务")
    void parseAudioSyncsMeetingAndCreatesTask() {
        MeetingFile f = file(1L, 2L, "AUDIO", "UPLOADED");
        Meeting m = meeting(2L, 1L);
        when(fileMapper.selectById(1L)).thenReturn(f);
        when(meetingService.getMeeting(2L)).thenReturn(m);
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        AiTaskVO task = new AiTaskVO();
        task.setTaskNo("task-1");
        when(aiTaskService.create(2L)).thenReturn(task);

        service.parse(1L, 1L);

        assertEquals("uploads/a.mp3", m.getAudioPath());
        assertEquals("a.mp3", m.getAudioName());
        assertEquals("PARSING", f.getParseStatus());
        assertEquals("task-1", f.getTaskNo());
        verify(meetingMapper).updateById(m);
        verify(fileMapper).updateById(f);
    }

    @Test
    @DisplayName("解析中的文件不能重复创建任务")
    void parsingFileCannotParseAgain() {
        MeetingFile f = file(1L, 2L, "AUDIO", "PARSING");
        when(fileMapper.selectById(1L)).thenReturn(f);
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class, () -> service.parse(1L, 1L));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("非组织者不能解析他人会议文件")
    void nonOrganizerCannotParse() {
        MeetingFile f = file(1L, 2L, "AUDIO", "UPLOADED");
        when(fileMapper.selectById(1L)).thenReturn(f);
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(9L)).thenReturn(user(9L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class, () -> service.parse(1L, 9L));

        assertEquals(403, ex.getCode());
    }

    private MeetingFile file(Long id, Long meetingId, String category, String status) {
        MeetingFile f = new MeetingFile();
        f.setId(id);
        f.setMeetingId(meetingId);
        f.setCategory(category);
        f.setParseStatus(status);
        f.setFilePath("uploads/a.mp3");
        f.setOriginalName("a.mp3");
        f.setFileSize(100L);
        f.setUploadedBy(1L);
        return f;
    }

    private Meeting meeting(Long id, Long organizerId) {
        Meeting m = new Meeting();
        m.setId(id);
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
