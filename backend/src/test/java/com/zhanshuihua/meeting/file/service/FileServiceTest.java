package com.zhanshuihua.meeting.file.service;

import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.dto.FileForm;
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
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("FileService 文件解析")
class FileServiceTest {

    @TempDir
    Path tempDir;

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
        FileContentReader contentReader = new FileContentReader();
        ReflectionTestUtils.setField(contentReader, "uploadDir", tempDir.toString());
        service = new FileService(fileMapper, meetingMapper, meetingService,
                aiTaskService, userMapper, mock(AuditService.class), contentReader);
        ReflectionTestUtils.setField(service, "uploadDir", tempDir.toString());
    }

    @Test
    @DisplayName("解析音频时同步会议录音并创建任务")
    void parseAudioSyncsMeetingAndCreatesTask() {
        MeetingFile file = file(1L, 2L, "AUDIO", "UPLOADED");
        Meeting meeting = meeting(2L, 1L);
        when(fileMapper.selectById(1L)).thenReturn(file);
        when(meetingService.getMeeting(2L)).thenReturn(meeting);
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        AiTaskVO task = new AiTaskVO();
        task.setTaskNo("task-1");
        when(aiTaskService.create(2L, 1L)).thenReturn(task);

        service.parse(1L, 1L);

        assertEquals("uploads/a.mp3", meeting.getAudioPath());
        assertEquals("a.mp3", meeting.getAudioName());
        assertEquals("QUEUED", file.getParseStatus());
        assertEquals("task-1", file.getTaskNo());
        verify(meetingMapper).updateById(meeting);
        verify(fileMapper).updateById(file);
    }

    @Test
    @DisplayName("解析中的文件不能重复创建任务")
    void parsingFileCannotParseAgain() {
        MeetingFile file = file(1L, 2L, "AUDIO", "PARSING");
        when(fileMapper.selectById(1L)).thenReturn(file);
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class, () -> service.parse(1L, 1L));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("非组织者不能解析他人会议文件")
    void nonOrganizerCannotParse() {
        MeetingFile file = file(1L, 2L, "AUDIO", "UPLOADED");
        when(fileMapper.selectById(1L)).thenReturn(file);
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(9L)).thenReturn(user(9L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class, () -> service.parse(1L, 9L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("空文件列表被拒绝")
    void emptyUploadRejected() {
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.upload(2L, new MultipartFile[0], 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("非法扩展名被拒绝")
    void illegalExtensionRejected() {
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        MultipartFile file = new MockMultipartFile("files", "virus.exe",
                "application/octet-stream", new byte[]{1, 2});

        BizException ex = assertThrows(BizException.class,
                () -> service.upload(2L, new MultipartFile[]{file}, 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("超过 2MB 的文字稿被拒绝")
    void oversizedTextRejected() {
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        byte[] content = new byte[2 * 1024 * 1024 + 1];
        MultipartFile file = new MockMultipartFile("files", "big.txt", "text/plain", content);

        BizException ex = assertThrows(BizException.class,
                () -> service.upload(2L, new MultipartFile[]{file}, 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("非法文件分类被拒绝")
    void illegalCategoryRejected() {
        when(fileMapper.selectById(1L)).thenReturn(file(1L, 2L, "AUDIO", "UPLOADED"));
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        FileForm form = new FileForm();
        form.setCategory("VIDEO");

        BizException ex = assertThrows(BizException.class, () -> service.update(1L, form, 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("标签最多保留 5 个且单个不超过 20 字")
    void tagsAreNormalized() {
        MeetingFile file = file(1L, 2L, "AUDIO", "UPLOADED");
        when(fileMapper.selectById(1L)).thenReturn(file);
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        FileForm form = new FileForm();
        form.setTags(java.util.List.of("111111111111111111111111", "b", "c", "d", "e", "file"));

        service.update(1L, form, 1L);

        ArgumentCaptor<MeetingFile> captor = ArgumentCaptor.forClass(MeetingFile.class);
        verify(fileMapper).updateById(captor.capture());
        String[] tags = captor.getValue().getTags().split(",");
        assertEquals(5, tags.length);
        assertEquals(20, tags[0].length());
        assertEquals("b", tags[1]);
    }

    @Test
    @DisplayName("删除不存在的文件返回 404")
    void deleteMissingFile() {
        when(fileMapper.selectById(99L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service.delete(99L, 1L));

        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("批量删除空列表被拒绝")
    void batchDeleteEmptyRejected() {
        BizException ex = assertThrows(BizException.class,
                () -> service.batchDelete(java.util.List.of(), 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("录音预览返回磁盘文件路径")
    void previewAudioReturnsExistingFile() throws Exception {
        Path audio = tempDir.resolve("a.mp3");
        Files.write(audio, new byte[]{1, 2, 3});
        when(fileMapper.selectById(1L)).thenReturn(file(1L, 2L, "AUDIO", "SUCCESS"));

        Path path = service.previewPath(1L);

        assertEquals(audio.toAbsolutePath().normalize(), path);
    }

    @Test
    @DisplayName("非录音文件不支持在线播放")
    void previewTextFileRejected() {
        when(fileMapper.selectById(1L)).thenReturn(file(1L, 2L, "TEXT", "SUCCESS"));

        BizException ex = assertThrows(BizException.class, () -> service.previewPath(1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("磁盘文件缺失时预览返回 404")
    void previewMissingFile() {
        when(fileMapper.selectById(1L)).thenReturn(file(1L, 2L, "AUDIO", "SUCCESS"));

        BizException ex = assertThrows(BizException.class, () -> service.previewPath(1L));

        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("录音的文字稿预览返回会议转写全文")
    void audioTextReturnsMeetingTranscript() {
        when(fileMapper.selectById(1L)).thenReturn(file(1L, 2L, "AUDIO", "SUCCESS"));
        Meeting meeting = meeting(2L, 1L);
        meeting.setTranscript("这是会议转写全文");
        when(meetingService.getMeeting(2L)).thenReturn(meeting);

        Map<String, Object> data = service.text(1L);

        assertEquals("这是会议转写全文", data.get("content"));
        assertEquals("a.mp3", data.get("fileName"));
    }

    @Test
    @DisplayName("文字稿文件预览返回文件内容")
    void textFilePreviewReturnsContent() throws Exception {
        Files.writeString(tempDir.resolve("a.txt"), "手工录入的文字稿");
        when(fileMapper.selectById(1L)).thenReturn(file(1L, 2L, "TEXT", "SUCCESS"));

        Map<String, Object> data = service.text(1L);

        assertEquals("手工录入的文字稿", data.get("content"));
    }

    @Test
    @DisplayName("批量预检区分可用与不可用文件")
    void batchPrecheckCountsEligibleAndUnavailable() throws Exception {
        Files.write(tempDir.resolve("a.mp3"), new byte[]{1, 2, 3});
        Files.writeString(tempDir.resolve("a.txt"), "会议文字稿");
        MeetingFile audio = file(1L, 2L, "AUDIO", "UPLOADED");
        MeetingFile text = file(2L, 2L, "TEXT", "UPLOADED");
        MeetingFile missing = file(3L, 2L, "AUDIO", "UPLOADED");
        missing.setStoredName("missing.mp3");
        when(fileMapper.selectList(any())).thenReturn(java.util.List.of(audio, text, missing));
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(aiTaskService.hasRunningTask(2L)).thenReturn(false);

        var result = service.batchPrecheck(2L, java.util.List.of(1L, 2L, 3L), 1L);

        assertEquals(2, result.getEligibleCount());
        assertEquals(1, result.getUnavailableCount());
        assertEquals(300L, result.getTotalSize());
        assertEquals(true, result.isCanStart());
    }

    @Test
    @DisplayName("已有运行中任务时批量预检不可开始")
    void batchPrecheckBlockedByRunningTask() throws Exception {
        Files.writeString(tempDir.resolve("a.txt"), "会议文字稿");
        MeetingFile text = file(1L, 2L, "TEXT", "UPLOADED");
        when(fileMapper.selectList(any())).thenReturn(java.util.List.of(text));
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(aiTaskService.hasRunningTask(2L)).thenReturn(true);

        var result = service.batchPrecheck(2L, java.util.List.of(1L), 1L);

        assertEquals(false, result.isCanStart());
        assertEquals(true, result.isRunning());
    }

    @Test
    @DisplayName("正在解析的文件不能进入批量任务")
    void batchPrecheckRejectsRunningFile() {
        MeetingFile text = file(1L, 2L, "TEXT", "EXTRACTING");
        text.setContent("内容");
        when(fileMapper.selectList(any())).thenReturn(java.util.List.of(text));
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(aiTaskService.hasRunningTask(2L)).thenReturn(false);

        var result = service.batchPrecheck(2L, java.util.List.of(1L), 1L);

        assertEquals(0, result.getEligibleCount());
        assertEquals(1, result.getUnavailableCount());
        assertEquals(false, result.isCanStart());
    }

    @Test
    @DisplayName("批量解析创建任务并把文件置为排队")
    void batchParseCreatesTaskAndQueuesFiles() throws Exception {
        Files.write(tempDir.resolve("a.mp3"), new byte[]{1, 2, 3});
        Files.writeString(tempDir.resolve("a.txt"), "会议文字稿");
        MeetingFile audio = file(1L, 2L, "AUDIO", "UPLOADED");
        MeetingFile text = file(2L, 2L, "TEXT", "UPLOADED");
        text.setContent("会议文字稿");
        when(fileMapper.selectList(any())).thenReturn(java.util.List.of(audio, text));
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(aiTaskService.hasRunningTask(2L)).thenReturn(false);
        AiTaskVO task = new AiTaskVO();
        task.setTaskNo("batch-1");
        when(aiTaskService.createBatch(eq(2L), anyList())).thenReturn(task);

        AiTaskVO result = service.batchParse(2L, java.util.List.of(1L, 2L), 1L);

        assertEquals("batch-1", result.getTaskNo());
        assertEquals("QUEUED", audio.getParseStatus());
        assertEquals("batch-1", audio.getTaskNo());
        assertEquals("QUEUED", text.getParseStatus());
        verify(fileMapper, times(2)).updateById(any(MeetingFile.class));
    }

    @Test
    @DisplayName("批量解析最多十个文件")
    void batchParseRejectsTooManyFiles() {
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.batchParse(2L, java.util.stream.LongStream.rangeClosed(1, 11)
                        .boxed().toList(), 1L));

        assertEquals(400, ex.getCode());
    }

    private MeetingFile file(Long id, Long meetingId, String category, String status) {
        MeetingFile file = new MeetingFile();
        file.setId(id);
        file.setMeetingId(meetingId);
        file.setCategory(category);
        file.setParseStatus(status);
        file.setStoredName("TEXT".equals(category) ? "a.txt" : "a.mp3");
        file.setFilePath("uploads/a.mp3");
        file.setOriginalName("a.mp3");
        file.setFileSize(100L);
        file.setUploadedBy(1L);
        return file;
    }

    private Meeting meeting(Long id, Long organizerId) {
        Meeting meeting = new Meeting();
        meeting.setId(id);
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
