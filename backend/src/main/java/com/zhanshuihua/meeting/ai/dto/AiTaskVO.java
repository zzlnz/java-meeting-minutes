package com.zhanshuihua.meeting.ai.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AiTaskVO {

    private String taskNo;
    private Long meetingId;
    private String meetingTitle;
    private String status;
    private String stage;
    private Integer progress;
    private String errorMsg;
    private Long costMs;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime finishedAt;
}
