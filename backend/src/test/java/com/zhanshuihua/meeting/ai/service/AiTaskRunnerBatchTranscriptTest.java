package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.ai.pipeline.MeetingTypeDetector;
import com.zhanshuihua.meeting.ai.pipeline.MinutesPipeline;
import com.zhanshuihua.meeting.ai.pipeline.MinutesReviewer;
import com.zhanshuihua.meeting.ai.pipeline.TranscriptCorrector;
import com.zhanshuihua.meeting.ai.asr.TranscribeService;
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

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("批量文件转写回写会议全文")
class AiTaskRunnerBatchTranscriptTest {

    private AiTaskMapper taskMapper;
    private AiBatchItemMapper batchItemMapper;
    private MeetingService meetingService;
    private MeetingFileMapper fileMapper;
    private MinutesPipeline pipeline;
    private TranscriptCorrector corrector;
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
        fileMapper = mock(MeetingFileMapper.class);
        pipeline = mock(MinutesPipeline.class);
        corrector = mock(TranscriptCorrector.class);
        runner = new AiTaskRunner(taskMapper, batchItemMapper, meetingService,
                mock(MinutesService.class), mock(TodoService.class), mock(TranscribeService.class),
                pipeline, mock(MinutesReviewer.class), mock(MeetingTypeDetector.class),
                corrector, mock(AiTraceService.class), mock(SysUserMapper.class),
                fileMapper, mock(FileContentReader.class));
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
        when(fileMapper.selectById(5L)).thenReturn(file);

        when(corrector.correct(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(pipeline.segment(anyString())).thenReturn(List.of());

        runner.run(1L);

        verify(meetingService).applyTranscript(9L, "嗯,大家下午好,咱们现在开会", "ASR");
    }
}