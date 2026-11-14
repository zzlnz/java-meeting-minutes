package com.zhanshuihua.meeting.todo.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class TodoForm {

    private Long meetingId;
    private Long minutesId;
    private Long assigneeId;

    @NotBlank(message = "待办内容不能为空")
    private String content;

    private String detail;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime dueTime;

    private String priority;
    private String source;
    private BigDecimal confidence;
    private String sourceQuote;
    private Integer needReview;

    /** true=创建后立即派发（必须同时给 assigneeId） */
    private Boolean dispatchNow;
}
