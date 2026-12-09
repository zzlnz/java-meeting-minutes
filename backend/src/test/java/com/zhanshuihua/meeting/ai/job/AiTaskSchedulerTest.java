package com.zhanshuihua.meeting.ai.job;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("AiTaskScheduler 启动与超时回收")
class AiTaskSchedulerTest {

    private AiTaskMapper taskMapper;
    private AiBatchItemMapper batchItemMapper;
    private MeetingFileMapper fileMapper;
    private AiTaskScheduler scheduler;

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
        fileMapper = mock(MeetingFileMapper.class);
        scheduler = new AiTaskScheduler(taskMapper, batchItemMapper, fileMapper);
    }

    @Test
    @DisplayName("应用启动时自动回收遗留运行中任务与关联文件")
    void reclaimInterruptedTasksOnStartupMarksOrphansFailed() {
        AiTask orphan = new AiTask();
        orphan.setId(12L);
        orphan.setTaskNo("orphan-1");
        orphan.setBizId(26L);
        orphan.setStatus("TRANSCRIBING");
        orphan.setBatchTotal(0);
        when(taskMapper.selectList(any())).thenReturn(List.of(orphan));

        scheduler.reclaimInterruptedTasksOnStartup();

        assertEquals("FAILED", orphan.getStatus());
        assertNotNull(orphan.getErrorMsg());
        verify(taskMapper).update(any(), any());
        verify(fileMapper).update(any(), any());
        verify(batchItemMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("批量任务启动回收时仅把未完成子项置为失败")
    void reclaimInterruptedBatchTasksSkipsSucceededItems() {
        AiTask orphanBatch = new AiTask();
        orphanBatch.setId(13L);
        orphanBatch.setTaskNo("batch-1");
        orphanBatch.setBizId(27L);
        orphanBatch.setStatus("EXTRACTING");
        orphanBatch.setBatchTotal(2);
        when(taskMapper.selectList(any())).thenReturn(List.of(orphanBatch));

        AiBatchItem doneItem = new AiBatchItem();
        doneItem.setId(1L);
        doneItem.setFileId(101L);
        doneItem.setStatus("SUCCESS");

        AiBatchItem pendingItem = new AiBatchItem();
        pendingItem.setId(2L);
        pendingItem.setFileId(102L);
        pendingItem.setStatus("EXTRACTING");
        when(batchItemMapper.selectList(any())).thenReturn(List.of(doneItem, pendingItem));

        scheduler.reclaimInterruptedTasksOnStartup();

        assertEquals("FAILED", orphanBatch.getStatus());
        assertEquals("SUCCESS", doneItem.getStatus());
        assertEquals("FAILED", pendingItem.getStatus());
        verify(batchItemMapper).updateById(pendingItem);
        verify(batchItemMapper, never()).updateById(doneItem);
        verify(fileMapper).update(any(), any());
    }
}
