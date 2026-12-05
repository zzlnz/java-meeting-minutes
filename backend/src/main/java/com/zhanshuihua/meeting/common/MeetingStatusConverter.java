package com.zhanshuihua.meeting.common;

import com.zhanshuihua.meeting.meeting.enums.MeetingStatus;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/**
 * 自定义类型转换器：把请求参数中的字符串转换为 MeetingStatus 枚举。
 * 例如 /api/statistics/meeting-status?status=published 可以正确绑定。
 */
@Component
public class MeetingStatusConverter implements Converter<String, MeetingStatus> {

    @Override
    public MeetingStatus convert(String source) {
        return MeetingStatus.from(source);
    }
}
