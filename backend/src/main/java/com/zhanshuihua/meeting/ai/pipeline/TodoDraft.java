package com.zhanshuihua.meeting.ai.pipeline;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 规则归一化之后的待办草稿，还没落库。
 */
@Data
public class TodoDraft {

    private String content;
    private String detail;
    private Long assigneeId;
    private String assigneeName;
    private LocalDateTime dueTime;
    private String priority = "NORMAL";
    private BigDecimal confidence;
    private String quote;
    private String sourceFile;
    private boolean needReview;
}
