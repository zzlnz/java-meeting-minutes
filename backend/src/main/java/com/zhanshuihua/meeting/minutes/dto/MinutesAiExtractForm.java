package com.zhanshuihua.meeting.minutes.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 手动纪要编辑器：根据摘要生成议题/决策的请求体。
 */
@Data
public class MinutesAiExtractForm {

    @NotNull(message = "会议 ID 不能为空")
    private Long meetingId;

    @NotBlank(message = "摘要不能为空")
    @Size(max = 2000, message = "摘要不能超过 2000 字")
    private String summary;
}
