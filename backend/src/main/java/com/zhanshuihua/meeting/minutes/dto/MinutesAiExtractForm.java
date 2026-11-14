package com.zhanshuihua.meeting.minutes.dto;

import lombok.Data;

/**
 * 手动纪要编辑器：根据摘要生成议题/决策的请求体。
 */
@Data
public class MinutesAiExtractForm {

    private Long meetingId;

    private String summary;
}
