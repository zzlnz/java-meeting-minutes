package com.zhanshuihua.meeting.minutes.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MinutesForm {

    /** 新建纪要时必填，由 Service 校验；编辑已有纪要时允许不传 */
    private Long meetingId;

    @NotBlank(message = "纪要摘要不能为空")
    @Size(max = 2000, message = "纪要摘要不能超过 2000 字")
    private String summary;

    /** JSON 数组字符串：[{"title":"","conclusion":""}] */
    @Size(max = 20000, message = "议题内容过长")
    private String topics;
    /** JSON 数组字符串：[{"content":"","quote":""}] */
    @Size(max = 20000, message = "决策内容过长")
    private String decisions;
    /** JSON 数组字符串：[{"content":"","assigneeId":1,"dueTime":"2026-11-13 18:00:00","priority":"NORMAL"}] */
    @Size(max = 20000, message = "待办内容过长")
    private String todos;
    /** true 表示保存后立即发布，手动写纪要也可一步完成 */
    private Boolean publishNow;
}
