package com.zhanshuihua.meeting.todo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 待办。source=AI 的条目必须经过人工确认才允许派发。
 */
@Data
@TableName("todo_item")
public class TodoItem {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long meetingId;
    private Long minutesId;
    private Long assigneeId;
    private Long creatorId;
    private String content;
    private String detail;
    private LocalDateTime dueTime;
    private String priority;
    private String status;
    private String source;
    private BigDecimal confidence;
    private String sourceQuote;
    private String sourceFile;
    private Integer needReview;
    /** DRAFT=待确认，DISPATCHED=已派发 */
    private String dispatchStatus;
    private LocalDateTime dispatchedAt;
    private Long dispatcherId;
    private LocalDateTime doneAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
