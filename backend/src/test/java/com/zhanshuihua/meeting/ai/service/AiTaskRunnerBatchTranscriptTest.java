package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.zhanshuihua.meeting.ai.asr.TranscribeResult;
import com.zhanshuihua.meeting.ai.asr.TranscribeService;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.MeetingTypeDetector;
import com.zhanshuihua.meeting.ai.pipeline.MinutesPipeline;
import com.zhanshuihua.meeting.ai.pipeline.MinutesReviewer;
import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
import com.zhanshuihua.meeting.ai.pipeline.TranscriptCorrector;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.file.service.FileContentReader;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.service.MinutesService;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.service.TodoService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("批量与单文件转写回写会议全文")
class AiTaskRunnerBatchTranscriptTest {

    private AiTaskMapper taskMapper;
    private AiBatchItemMapper batchItemMapper;
    private MeetingService meetingService;
    private MinutesService minutesService;
    private TodoService todoService;
    private TranscribeService transcribeService;
    private MeetingFileMapper fileMapper;
    private MinutesPipeline pipeline;
    private MinutesReviewer reviewer;
    private MeetingTypeDetector typeDetector;
    private TranscriptCorrector corrector;
    private FileContentReader contentReader;
    private AiTaskRunner runner;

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
        minutesService = mock(MinutesService.class);
        todoService = mock(TodoService.class);
        transcribeService = mock(TranscribeService.class);
        fileMapper = mock(MeetingFileMapper.class);
        pipeline = mock(MinutesPipeline.class);
        reviewer = mock(MinutesReviewer.class);
        typeDetector = mock(MeetingTypeDetector.class);
        corrector = mock(TranscriptCorrector.class);
        contentReader = mock(FileContentReader.class);
        runner = new AiTaskRunner(taskMapper, batchItemMapper, meetingService,
                minutesService, todoService, transcribeService,
                pipeline, reviewer, typeDetector,
                corrector, mock(AiTraceService.class), mock(SysUserMapper.class),
                fileMapper, contentReader);
    }

    @Test
    @DisplayName("批量音频文件转写后回写 meeting.transcript，来源标 ASR")
    void batchAudioTranscriptWrittenBackToMeeting() {
        AiTask task = new AiTask();
        task.setId(1L);
        task.setTaskNo("T1");
        task.setBizId(9L);
        task.setBatchTotal(1);
        when(taskMapper.selectById(1L)).thenReturn(task);

        AiBatchItem item = new AiBatchItem();
        item.setId(3L);
        item.setBatchTaskNo("T1");
        item.setFileId(5L);
        item.setFileName("会议音频1.mp3");
        item.setCategory("AUDIO");
        when(batchItemMapper.selectList(any())).thenReturn(List.of(item));

        Meeting meeting = new Meeting();
        meeting.setId(9L);
        when(meetingService.getMeeting(9L)).thenReturn(meeting);
        when(meetingService.participantUsers(9L)).thenReturn(List.of());

        MeetingFile file = new MeetingFile();
        file.setId(5L);
        file.setMeetingId(9L);
        file.setCategory("AUDIO");
        file.setContent("嗯,大家下午好,咱们现在开会");
        file.setAsrModel("腾讯云 ASR · 普通话（16k_zh）");
        when(fileMapper.selectById(5L)).thenReturn(file);

        when(corrector.correct(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(pipeline.segment(anyString())).thenReturn(List.of());

        runner.run(1L);

        verify(meetingService).applyTranscript(9L, "嗯,大家下午好,咱们现在开会", "ASR", "腾讯云 ASR · 普通话（16k_zh）");
    }

    @Test
    @DisplayName("多文件批量解析将全部成功文件合并回写会议全文")
    void batchMultiFilesCombinedTranscriptWrittenBackToMeeting() {
        AiTask task = new AiTask();
        task.setId(2L);
        task.setTaskNo("T2");
        task.setBizId(10L);
        task.setBatchTotal(2);
        when(taskMapper.selectById(2L)).thenReturn(task);

        AiBatchItem textItem = new AiBatchItem();
        textItem.setId(11L);
        textItem.setBatchTaskNo("T2");
        textItem.setFileId(21L);
        textItem.setFileName("会议笔记.md");
        textItem.setCategory("TEXT");

        AiBatchItem audioItem = new AiBatchItem();
        audioItem.setId(12L);
        audioItem.setBatchTaskNo("T2");
        audioItem.setFileId(22L);
        audioItem.setFileName("会议录音.mp3");
        audioItem.setCategory("AUDIO");

        when(batchItemMapper.selectList(any())).thenReturn(List.of(textItem, audioItem));

        Meeting meeting = new Meeting();
        meeting.setId(10L);
        meeting.setTitle("批量双文件测试");
        when(meetingService.getMeeting(10L)).thenReturn(meeting);
        when(meetingService.participantUsers(10L)).thenReturn(List.of());

        MeetingFile textFile = new MeetingFile();
        textFile.setId(21L);
        textFile.setMeetingId(10L);
        textFile.setCategory("TEXT");
        textFile.setOriginalName("会议笔记.md");
        textFile.setContent("第一份文件文字稿正文");
        when(fileMapper.selectById(21L)).thenReturn(textFile);

        MeetingFile audioFile = new MeetingFile();
        audioFile.setId(22L);
        audioFile.setMeetingId(10L);
        audioFile.setCategory("AUDIO");
        audioFile.setOriginalName("会议录音.mp3");
        audioFile.setFilePath("uploads/demo_audio.mp3");
        when(fileMapper.selectById(22L)).thenReturn(audioFile);

        when(transcribeService.transcribeDetail(eq("uploads/demo_audio.mp3"), anyList()))
                .thenReturn(new TranscribeResult("第二份文件语音转写正文", "[]", "腾讯云 ASR · 中英粤（16k_zh-PY）"));
        when(corrector.correct(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(pipeline.segment(anyString())).thenAnswer(inv -> List.of((String) inv.getArgument(0)));

        AiMinutesJson part = emptyMinutesJson();
        when(pipeline.extract(anyLong(), eq(meeting), anyString(), anyInt(), anyInt(), anyList())).thenReturn(part);
        when(pipeline.merge(anyLong(), eq(meeting), anyList())).thenReturn(part);
        when(pipeline.mergeFiles(anyLong(), eq(meeting), anyList())).thenReturn(part);

        NormalizedMinutes normalized = emptyNormalized();
        when(pipeline.normalize(any(), eq(meeting), anyList(), anyString())).thenReturn(normalized);
        when(reviewer.review(eq(normalized), anyString(), anyString()))
                .thenReturn(new MinutesReviewer.ReviewResult(List.of(), 0));
        when(minutesService.saveAiDraft(eq(10L), eq(normalized), eq(2L), anyList(), any(), eq("T2"), anyList()))
                .thenReturn(100L);
        when(todoService.createAiTodos(eq(10L), eq(100L), anyList(), anyLong())).thenReturn(0);

        runner.run(2L);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(meetingService).replaceTranscript(
                eq(10L), captor.capture(), eq("ASR"), eq("腾讯云 ASR · 中英粤（16k_zh-PY）"));
        String combined = captor.getValue();
        assertTrue(combined.contains("【会议笔记.md】"));
        assertTrue(combined.contains("第一份文件文字稿正文"));
        assertTrue(combined.contains("【会议录音.mp3】"));
        assertTrue(combined.contains("第二份文件语音转写正文"));
        assertEquals("腾讯云 ASR · 中英粤（16k_zh-PY）", audioFile.getAsrModel());
        assertEquals("腾讯云 ASR · 中英粤（16k_zh-PY）", task.getAsrModel());
    }

    @Test
    @DisplayName("显式单文件解析新音频时不复用会议已有旧转写")
    void explicitSingleAudioParseDoesNotReuseOldMeetingTranscript() {
        AiTask task = new AiTask();
        task.setId(3L);
        task.setTaskNo("T3");
        task.setBizId(12L);
        task.setBatchTotal(0);
        when(taskMapper.selectById(3L)).thenReturn(task);

        MeetingFile audioFile = new MeetingFile();
        audioFile.setId(31L);
        audioFile.setMeetingId(12L);
        audioFile.setCategory("AUDIO");
        audioFile.setOriginalName("新录音.mp3");
        audioFile.setFilePath("uploads/new_audio.mp3");
        audioFile.setTaskNo("T3");
        when(fileMapper.selectOne(any())).thenReturn(audioFile);

        Meeting meeting = new Meeting();
        meeting.setId(12L);
        meeting.setTitle("单文件重解析测试");
        meeting.setTemplateType("GENERAL");
        meeting.setTranscript("旧会议文字稿全文，不应被复用");
        meeting.setTranscriptSource("MANUAL");
        when(meetingService.getMeeting(12L)).thenReturn(meeting);
        when(meetingService.participantUsers(12L)).thenReturn(List.of());

        when(transcribeService.transcribeDetail(eq("uploads/new_audio.mp3"), anyList()))
                .thenReturn(new TranscribeResult("新录音真实语音转写全文", "[]",
                        "本地 Whisper · 普通话（faster-whisper-large-v3-turbo-ct2）"));
        when(corrector.correct(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(typeDetector.detect(any(), anyString(), anyString()))
                .thenReturn(new MeetingTypeDetector.Detection("GENERAL", "GENERAL", "SKIPPED", "SKIPPED", "ok"));
        when(pipeline.segment("新录音真实语音转写全文")).thenReturn(List.of("新录音真实语音转写全文"));

        AiMinutesJson part = emptyMinutesJson();
        when(pipeline.extract(anyLong(), eq(meeting), anyString(), anyInt(), anyInt(), anyList())).thenReturn(part);
        when(pipeline.merge(anyLong(), eq(meeting), anyList())).thenReturn(part);

        NormalizedMinutes normalized = emptyNormalized();
        when(pipeline.normalize(any(), eq(meeting), anyList(), eq("新录音真实语音转写全文"))).thenReturn(normalized);
        when(reviewer.review(eq(normalized), eq("新录音真实语音转写全文"), anyString()))
                .thenReturn(new MinutesReviewer.ReviewResult(List.of(), 0));
        when(minutesService.saveAiDraft(eq(12L), eq(normalized), eq(3L), anyList(), any(), isNull(), anyList()))
                .thenReturn(101L);
        when(todoService.createAiTodos(eq(12L), eq(101L), anyList(), anyLong())).thenReturn(0);

        runner.run(3L);

        verify(transcribeService).transcribeDetail(eq("uploads/new_audio.mp3"), anyList());
        verify(meetingService).replaceTranscript(
                12L, "新录音真实语音转写全文", "ASR",
                "本地 Whisper · 普通话（faster-whisper-large-v3-turbo-ct2）");
        assertEquals("新录音真实语音转写全文", audioFile.getContent());
        assertEquals("ASR", audioFile.getContentSource());
        assertEquals("本地 Whisper · 普通话（faster-whisper-large-v3-turbo-ct2）", audioFile.getAsrModel());
        assertEquals("本地 Whisper · 普通话（faster-whisper-large-v3-turbo-ct2）", task.getAsrModel());
        assertNotNull(task.getAsrCostMs());
        assertNotNull(task.getLlmCostMs());
        assertNotNull(task.getCostMs());
        assertTrue(task.getAsrCostMs() >= 0L);
        assertTrue(task.getLlmCostMs() >= 0L);
        assertEquals(100, task.getProgress());
    }

    private AiMinutesJson emptyMinutesJson() {
        AiMinutesJson json = new AiMinutesJson();
        json.setSummary("摘要");
        json.setTopics(List.of());
        json.setDecisions(List.of());
        json.setTodos(List.of());
        json.setConflicts(List.of());
        return json;
    }

    private NormalizedMinutes emptyNormalized() {
        NormalizedMinutes normalized = new NormalizedMinutes();
        normalized.setSummary("摘要");
        normalized.setTopics(List.of());
        normalized.setDecisions(List.of());
        normalized.setTodos(List.of());
        normalized.setConflicts(List.of());
        return normalized;
    }
}
