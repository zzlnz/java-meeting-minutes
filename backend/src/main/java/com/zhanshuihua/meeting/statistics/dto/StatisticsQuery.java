package com.zhanshuihua.meeting.statistics.dto;

import com.zhanshuihua.meeting.meeting.enums.MeetingStatus;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * 统计查询条件：演示 @ModelAttribute 表单/查询参数对象绑定。
 */
@Data
public class StatisticsQuery {

    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate startDate;

    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate endDate;

    private MeetingStatus status;
}
