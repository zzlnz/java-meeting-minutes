package com.zhanshuihua.meeting.file.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhanshuihua.meeting.ai.asr.CloudTranscribeService;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.dto.BatchPrecheckVO;
import com.zhanshuihua.meeting.file.dto.FileForm;
import com.zhanshuihua.meeting.file.dto.UploadDuplicateCheckRequest;
import com.zhanshuihua.meeting.file.dto.UploadDuplicateCheckVO;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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

    @Test
    @DisplayName("批量预检区分云端引擎与已转写复用并给出秒级分阶段预估")
    @SuppressWarnings("unchecked")
    void batchPrecheckUsesEngineAwareSplitEstimate() throws Exception {
        Files.write(tempDir.resolve("demo.mp3"), new byte[2_188_800]);
        Files.write(tempDir.resolve("reused.mp3"), new byte[1_800_000]);

        AiProperties props = new AiProperties();
        props.getLlm().setProvider("cloud");
        props.getLlm().setModel("qwen-max");
        props.getLlm().setChunkSize(4500);

        CloudTranscribeService cloudAsr = mock(CloudTranscribeService.class);
        when(cloudAsr.isCloudAsrActive()).thenReturn(true);
        when(cloudAsr.activeAsrLabel()).thenReturn("腾讯云 ASR · 中英粤");

        ObjectProvider<CloudTranscribeService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(cloudAsr);

        FileContentReader contentReader = new FileContentReader();
        ReflectionTestUtils.setField(contentReader, "uploadDir", tempDir.toString());
        FileService cloudService = new FileService(fileMapper, meetingMapper, meetingService,
                aiTaskService, userMapper, mock(AuditService.class), contentReader, props, provider);
        ReflectionTestUtils.setField(cloudService, "uploadDir", tempDir.toString());

        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(aiTaskService.hasRunningTask(2L)).thenReturn(false);

        MeetingFile pending = file(1L, 2L, "AUDIO", "UPLOADED");
        pending.setStoredName("demo.mp3");
        pending.setFilePath("uploads/demo.mp3");
        pending.setFileExt("mp3");
        pending.setFileSize(2_188_800L);

        MeetingFile reused = file(2L, 2L, "AUDIO", "SUCCESS");
        reused.setStoredName("reused.mp3");
        reused.setFilePath("uploads/reused.mp3");
        reused.setFileExt("mp3");
        reused.setFileSize(1_800_000L);
        reused.setContent("这是一段已经转写完成的会议记录全文。");

        when(fileMapper.selectList(any())).thenReturn(List.of(pending, reused));

        BatchPrecheckVO vo = cloudService.batchPrecheck(2L, List.of(1L, 2L), 1L);

        assertTrue(vo.getEstimatedAsrSeconds() > 0 && vo.getEstimatedAsrSeconds() < 30);
        assertTrue(vo.getEstimatedLlmSeconds() >= 14 && vo.getEstimatedLlmSeconds() <= 35);
        assertTrue(vo.getEstimatedText().contains("秒"));
        assertEquals("腾讯云 ASR · 中英粤 + 云端 qwen-max", vo.getEngineSummary());

        when(fileMapper.selectList(any())).thenReturn(List.of(reused));
        BatchPrecheckVO reusedOnly = cloudService.batchPrecheck(2L, List.of(2L), 1L);
        assertEquals(0, reusedOnly.getEstimatedAsrSeconds());
        assertEquals("免转写", reusedOnly.getEstimatedAsrText());
    }

    @Test
    @DisplayName("同内容改名音频被 409 拦截，force=true 可强制上传并记录指纹")
    void duplicateAudioBlockedAndForceUploadSucceeds() throws Exception {
        byte[] bytes = "audio-binary-demo-payload".getBytes(StandardCharsets.UTF_8);
        String hash = FileService.sha256Stream(new ByteArrayInputStream(bytes));

        MeetingFile existing = file(10L, 2L, "AUDIO", "UPLOADED");
        existing.setOriginalName("origin.mp3");
        existing.setContentHash(hash);

        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(fileMapper.selectList(any())).thenReturn(List.of(existing), List.of());

        MockMultipartFile dupUpload = new MockMultipartFile("files", "renamed.mp3", "audio/mpeg", bytes);
        BizException ex = assertThrows(BizException.class,
                () -> service.upload(2L, new MultipartFile[]{dupUpload}, 1L));

        assertEquals(409, ex.getCode());
        assertTrue(ex.getData() instanceof UploadDuplicateCheckVO);
        UploadDuplicateCheckVO check = (UploadDuplicateCheckVO) ex.getData();
        assertTrue(check.isHasDuplicates());
        assertEquals("SAME_CONTENT_IN_MEETING", check.getDuplicates().get(0).getMatchType());
        verify(fileMapper, never()).insert(any(MeetingFile.class));

        when(fileMapper.insert(any(MeetingFile.class))).thenAnswer(inv -> {
            MeetingFile saved = inv.getArgument(0);
            saved.setId(11L);
            return 1;
        });
        List<Long> ids = service.upload(2L, new MultipartFile[]{dupUpload}, 1L, true);
        assertEquals(List.of(11L), ids);
        ArgumentCaptor<MeetingFile> captor = ArgumentCaptor.forClass(MeetingFile.class);
        verify(fileMapper).insert(captor.capture());
        assertEquals(hash, captor.getValue().getContentHash());
        assertEquals("renamed.mp3", captor.getValue().getOriginalName());
    }

    @Test
    @DisplayName("同内容不同 BOM 与换行符的文字稿触发查重且支持强制上传")
    void duplicateTextNormalizedBlockedAndForceUploadSucceeds() {
        String text1 = "第一行议题\n第二行决议：下周三联调";
        String text2 = "\uFEFF  第一行议题\r\n第二行决议：下周三联调 \r\n";

        MeetingFile existing = file(20L, 2L, "TEXT", "UPLOADED");
        existing.setOriginalName("notes_v1.txt");
        existing.setContent(text1);
        existing.setContentHash(null);

        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(fileMapper.selectList(any())).thenReturn(List.of(existing), List.of());

        MockMultipartFile dupText = new MockMultipartFile("files", "notes_v2.txt",
                "text/plain", text2.getBytes(StandardCharsets.UTF_8));
        BizException ex = assertThrows(BizException.class,
                () -> service.upload(2L, new MultipartFile[]{dupText}, 1L, false));

        assertEquals(409, ex.getCode());
        UploadDuplicateCheckVO check = (UploadDuplicateCheckVO) ex.getData();
        assertNotNull(check);
        assertEquals("SAME_CONTENT_IN_MEETING", check.getDuplicates().get(0).getMatchType());

        when(fileMapper.insert(any(MeetingFile.class))).thenAnswer(inv -> {
            MeetingFile saved = inv.getArgument(0);
            saved.setId(21L);
            return 1;
        });
        List<Long> ids = service.upload(2L, new MultipartFile[]{dupText}, 1L, true);
        assertEquals(List.of(21L), ids);
    }

    @Test
    @DisplayName("checkDuplicates 识别同名、跨会议同内容与批次内重复")
    void checkDuplicatesCoversSameNameCrossMeetingAndBatch() {
        MeetingFile sameMeeting = file(30L, 2L, "TEXT", "UPLOADED");
        sameMeeting.setOriginalName("minutes.txt");
        sameMeeting.setContentHash("aaaa");

        MeetingFile otherMeetingFile = file(31L, 9L, "AUDIO", "SUCCESS");
        otherMeetingFile.setOriginalName("remote.mp3");
        otherMeetingFile.setContentHash("bbbb");

        Meeting otherMeeting = meeting(9L, 1L);
        otherMeeting.setTitle("Q4 架构评审会");

        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(fileMapper.selectList(any())).thenReturn(List.of(sameMeeting), List.of(otherMeetingFile));
        when(meetingMapper.selectBatchIds(any())).thenReturn(List.of(otherMeeting));

        UploadDuplicateCheckRequest.FileCandidate c1 = new UploadDuplicateCheckRequest.FileCandidate();
        c1.setOriginalName("MINUTES.txt");
        c1.setContentHash("cccc");

        UploadDuplicateCheckRequest.FileCandidate c2 = new UploadDuplicateCheckRequest.FileCandidate();
        c2.setOriginalName("local_copy.mp3");
        c2.setContentHash("bbbb");

        UploadDuplicateCheckRequest.FileCandidate c3 = new UploadDuplicateCheckRequest.FileCandidate();
        c3.setOriginalName("unique.mp3");
        c3.setContentHash("dddd");

        UploadDuplicateCheckRequest.FileCandidate c4 = new UploadDuplicateCheckRequest.FileCandidate();
        c4.setOriginalName("unique_dup.mp3");
        c4.setContentHash("dddd");

        UploadDuplicateCheckVO vo = service.checkDuplicates(2L, List.of(c1, c2, c3, c4), 1L);
        assertTrue(vo.isHasDuplicates());
        assertEquals(4, vo.getTotalChecked());
        assertEquals(3, vo.getDuplicateCount());
        assertEquals("SAME_NAME_IN_MEETING", vo.getDuplicates().get(0).getMatchType());
        assertEquals("SAME_CONTENT_OTHER_MEETING", vo.getDuplicates().get(1).getMatchType());
        assertTrue(vo.getDuplicates().get(1).getReason().contains("Q4 架构评审会"));
        assertEquals("DUPLICATE_IN_BATCH", vo.getDuplicates().get(2).getMatchType());
        assertEquals(3, vo.getDuplicates().get(2).getIndex());
    }

    @Test
    @DisplayName("文件文本预览接口返回实际转写模型或回退会议级转写模型")
    void textReturnsFileOrMeetingAsrModel() {
        MeetingFile fileWithModel = file(1L, 2L, "AUDIO", "SUCCESS");
        fileWithModel.setContent("音频转写正文");
        fileWithModel.setContentSource("ASR");
        fileWithModel.setAsrModel("腾讯云 ASR · 中英粤（16k_zh-PY）");
        when(fileMapper.selectById(1L)).thenReturn(fileWithModel);

        var data1 = service.text(1L);
        assertEquals("腾讯云 ASR · 中英粤（16k_zh-PY）", data1.get("asrModel"));

        MeetingFile fallbackFile = file(2L, 3L, "AUDIO", "SUCCESS");
        when(fileMapper.selectById(2L)).thenReturn(fallbackFile);
        Meeting meeting = meeting(3L, 1L);
        meeting.setTranscript("会议级兜底全文");
        meeting.setTranscriptModel("本地 Whisper · 自动（faster-whisper-large-v3-turbo-ct2）");
        when(meetingService.getMeeting(3L)).thenReturn(meeting);

        var data2 = service.text(2L);
        assertEquals("本地 Whisper · 自动（faster-whisper-large-v3-turbo-ct2）", data2.get("asrModel"));
    }

    @Test
    @DisplayName("上传音频仅保存为 UPLOADED，不自动创建转写任务，且分页准确返回 hasContent")
    void uploadAudioDoesNotAutoTriggerTaskAndPageReportsHasContent() {
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(fileMapper.selectList(any())).thenReturn(List.of(), List.of());
        when(fileMapper.insert(any(MeetingFile.class))).thenAnswer(inv -> {
            MeetingFile saved = inv.getArgument(0);
            saved.setId(55L);
            return 1;
        });
        MockMultipartFile audio = new MockMultipartFile("files", "meeting.mp3",
                "audio/mpeg", new byte[]{1, 2, 3, 4});

        List<Long> ids = service.upload(2L, new MultipartFile[]{audio}, 1L, false);

        assertEquals(List.of(55L), ids);
        ArgumentCaptor<MeetingFile> captor = ArgumentCaptor.forClass(MeetingFile.class);
        verify(fileMapper).insert(captor.capture());
        assertEquals("UPLOADED", captor.getValue().getParseStatus());
        verify(aiTaskService, never()).create(any(), any());
        verify(aiTaskService, never()).createBatch(any(), anyList());

        MeetingFile pending = file(55L, 2L, "AUDIO", "UPLOADED");
        MeetingFile transcribed = file(56L, 2L, "AUDIO", "SUCCESS");
        transcribed.setContent("已完成 ASR 转写");
        Page<MeetingFile> page = new Page<>(1, 50);
        page.setTotal(2);
        page.setRecords(List.of(pending, transcribed));
        when(fileMapper.selectPage(any(), any())).thenReturn(page);
        SysUser uploader = user(1L, "EMPLOYEE");
        uploader.setName("张三");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(uploader));

        var voPage = service.page(1, 50, 2L, null, null, null);
        assertEquals(2, voPage.getRecords().size());
        assertFalse(voPage.getRecords().get(0).isHasContent());
        assertTrue(voPage.getRecords().get(1).isHasContent());
    }

    @Test
    @DisplayName("极短或极小未转写音频在预检中仍计入待转写音频数并给出正 ASR 预估")
    void batchPrecheckMarksTinyPendingAudioAsNeedingAsr() throws Exception {
        Files.write(tempDir.resolve("tiny.mp3"), new byte[]{1, 2, 3, 4});
        when(meetingService.getMeeting(2L)).thenReturn(meeting(2L, 1L));
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(aiTaskService.hasRunningTask(2L)).thenReturn(false);

        MeetingFile tinyAudio = file(60L, 2L, "AUDIO", "UPLOADED");
        tinyAudio.setStoredName("tiny.mp3");
        tinyAudio.setFilePath("uploads/tiny.mp3");
        tinyAudio.setFileExt("mp3");
        tinyAudio.setFileSize(4L);
        when(fileMapper.selectList(any())).thenReturn(List.of(tinyAudio));

        BatchPrecheckVO vo = service.batchPrecheck(2L, List.of(60L), 1L);

        assertEquals(1, vo.getPendingAudioCount());
        assertTrue(vo.getEstimatedAsrSeconds() > 0);
        assertFalse("免转写".equals(vo.getEstimatedAsrText()));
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
