package com.zhanshuihua.meeting.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 任务：异步状态机的载体，前端靠轮询这个表看进度。
 */
@Data
@TableName("ai_task")
public class AiTask {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String taskNo;
    private String bizType;
    private Long bizId;
    private String status;
    private String stage;
    private Integer progress;
    private String errorMsg;
    private String model;
    private String asrModel;
    private String transcriptHash;
    private Long costMs;
    private Long asrCostMs;
    private Long llmCostMs;
    private Integer retryCount;
    /** 批量文件总数；0 表示单文件任务 */
    private Integer batchTotal;
    private Integer batchSucceeded;
    private Integer batchFailed;
    private String currentFile;
    private LocalDateTime createdAt;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private LocalDateTime updatedAt;
}
