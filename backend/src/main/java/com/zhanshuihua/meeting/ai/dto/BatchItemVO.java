package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * 批量任务中单个文件的进度快照，供前端文件卡片实时更新。
 */
@Data
public class BatchItemVO {

    private Long fileId;
    private String fileName;
    private String category;
    private String status;
    private String stage;
    private Integer progress;
    private String errorMsg;
}
