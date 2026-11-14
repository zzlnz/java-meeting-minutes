package com.zhanshuihua.meeting.minutes.dto;

import lombok.Data;

@Data
public class MinutesForm {

    private Long meetingId;
    private String summary;
    /** JSON 数组字符串：[{"title":"","conclusion":""}] */
    private String topics;
    /** JSON 数组字符串：[{"content":"","quote":""}] */
    private String decisions;
    /** JSON 数组字符串：[{"content":"","assigneeId":1,"dueTime":"2026-11-13 18:00:00","priority":"NORMAL"}] */
    private String todos;
    /** true 表示保存后立即发布，手动写纪要也可一步完成 */
    private Boolean publishNow;
}
