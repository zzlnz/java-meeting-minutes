package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * 统一纪要的来源文件信息，序列化后存入 meeting_minutes.source_files。
 */
@Data
public class BatchSourceFile {

    private Long fileId;
    private String fileName;
    private String category;
    /** SUCCESS / FAILED */
    private String status;
}
