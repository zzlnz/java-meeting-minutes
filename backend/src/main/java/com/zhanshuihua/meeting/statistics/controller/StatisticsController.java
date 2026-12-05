package com.zhanshuihua.meeting.statistics.controller;

import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.meeting.enums.MeetingStatus;
import com.zhanshuihua.meeting.statistics.dto.StatisticsQuery;
import com.zhanshuihua.meeting.statistics.mapper.StatisticsMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 会议统计接口：演示 @DateTimeFormat 日期绑定与自定义 MeetingStatus 枚举转换。
 */
@RestController
@RequestMapping("/api/statistics")
@RequiredArgsConstructor
public class StatisticsController {

    private final StatisticsMapper statisticsMapper;

    @GetMapping("/meeting-status")
    public Result<List<Map<String, Object>>> meetingStatus(
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
            @RequestParam(required = false) MeetingStatus status) {
        return Result.ok(statisticsMapper.countByStatus(
                startDate, endDate, status == null ? null : status.name()));
    }

    /** 同一个查询的 @ModelAttribute 绑定版本，演示对象级数据绑定 */
    @GetMapping("/meeting-status/form")
    public Result<List<Map<String, Object>>> meetingStatusByForm(
            @ModelAttribute StatisticsQuery query) {
        return Result.ok(statisticsMapper.countByStatus(
                query.getStartDate(), query.getEndDate(),
                query.getStatus() == null ? null : query.getStatus().name()));
    }
}
