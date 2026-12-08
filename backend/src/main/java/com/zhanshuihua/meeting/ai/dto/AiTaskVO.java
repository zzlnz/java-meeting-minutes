package com.zhanshuihua.meeting.ai.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class AiTaskVO {

    private String taskNo;
    private Long meetingId;
    private String meetingTitle;
    private String status;
    private String stage;
    private Integer progress;
    private String errorMsg;
    private String model;
    private String asrModel;
    private String provider;
    private Long costMs;
    private Long asrCostMs;
    private Long llmCostMs;
    private Integer batchTotal;
    private Integer batchSucceeded;
    private Integer batchFailed;
    private String currentFile;
    private List<BatchItemVO> items;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime finishedAt;
}
