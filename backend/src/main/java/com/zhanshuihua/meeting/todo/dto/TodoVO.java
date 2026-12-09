package com.zhanshuihua.meeting.todo.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class TodoVO {

    private Long id;
    private Long meetingId;
    private Long minutesId;
    private String meetingTitle;
    private Long assigneeId;
    private String assigneeName;
    private Long creatorId;
    private String creatorName;
    private String content;
    private String detail;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime dueTime;

    private String priority;
    private String status;
    private String source;
    private BigDecimal confidence;
    private String sourceQuote;
    private String sourceFile;
    private Integer needReview;
    private String dispatchStatus;
    private Long dispatcherId;
    private String dispatcherName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime dispatchedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime doneAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
}
