package com.zhanshuihua.meeting.meeting.enums;

import com.zhanshuihua.meeting.common.BizException;

/**
 * 会议状态枚举：与 MeetingService.TRANSITIONS 中的状态保持一致。
 */
public enum MeetingStatus {
    DRAFT,
    ONGOING,
    FINISHED,
    MINUTES_PENDING,
    PUBLISHED,
    CANCELLED;

    public static MeetingStatus from(String value) {
        if (value == null || value.isBlank()) {
            throw new BizException(400, "会议状态不能为空");
        }
        try {
            return MeetingStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(400, "非法的会议状态：" + value);
        }
    }
}
