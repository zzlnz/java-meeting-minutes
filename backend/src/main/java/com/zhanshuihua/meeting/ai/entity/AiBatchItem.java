package com.zhanshuihua.meeting.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 批量生成纪要时，每个文件的独立执行状态与结构化抽取结果。
 */
@Data
@TableName("ai_batch_item")
public class AiBatchItem {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String batchTaskNo;
    private Long fileId;
    private String fileName;
    /** AUDIO / TEXT */
    private String category;
    /** QUEUED / TRANSCRIBING / EXTRACTING / SUCCESS / FAILED */
    private String status;
    private String stage;
    private Integer progress;
    private String errorMsg;
    /** 该文件的结构化抽取结果 JSON */
    private String extractJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
