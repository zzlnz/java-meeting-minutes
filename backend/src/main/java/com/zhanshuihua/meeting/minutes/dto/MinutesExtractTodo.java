package com.zhanshuihua.meeting.minutes.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 从摘要中识别出的待办建议；负责人已经解析成会议成员 ID。
 */
@Data
public class MinutesExtractTodo {

    private String content;
    private Long assigneeId;
    private String assigneeName;
    private LocalDateTime dueTime;
    private String priority;
    private String quote;
}
