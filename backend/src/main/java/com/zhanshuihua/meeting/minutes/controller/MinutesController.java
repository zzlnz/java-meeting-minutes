package com.zhanshuihua.meeting.minutes.controller;

import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.minutes.dto.MinutesAiExtractForm;
import com.zhanshuihua.meeting.minutes.dto.MinutesExtractResult;
import com.zhanshuihua.meeting.minutes.dto.MinutesForm;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.service.MinutesService;
import com.zhanshuihua.meeting.minutes.service.MinutesSummaryAiService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/minutes")
@RequiredArgsConstructor
public class MinutesController {

    private final MinutesService minutesService;
    private final MinutesSummaryAiService minutesSummaryAiService;

    @GetMapping("/{id}")
    public Result<MeetingMinutes> get(@PathVariable Long id) {
        return Result.ok(minutesService.get(id));
    }

    @GetMapping("/meeting/{meetingId}/latest")
    public Result<MeetingMinutes> latest(@PathVariable Long meetingId) {
        return Result.ok(minutesService.latest(meetingId));
    }

    @GetMapping("/meeting/{meetingId}/versions")
    public Result<List<MeetingMinutes>> versions(@PathVariable Long meetingId) {
        return Result.ok(minutesService.versions(meetingId));
    }

    /**
     * 手动纪要编辑器专用：根据摘要生成议题和决策，不落库，由用户确认后保存。
     */
    @PostMapping("/ai/extract")
    public Result<MinutesExtractResult> extract(@RequestBody @Valid MinutesAiExtractForm form,
                                                @RequestParam Long userId) {
        minutesService.assertCanExtract(form.getMeetingId(), userId);
        return Result.ok(minutesSummaryAiService.extract(form.getMeetingId(), form.getSummary()));
    }

    @PostMapping
    public Result<Long> create(@RequestBody @Valid MinutesForm form,
                               @RequestParam Long userId) {
        return Result.ok(minutesService.createManual(form, userId));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody @Valid MinutesForm form,
                               @RequestParam Long userId) {
        minutesService.update(id, form, userId);
        return Result.ok();
    }

    @PostMapping("/{id}/publish")
    public Result<Void> publish(@PathVariable Long id,
                                @RequestParam Long userId) {
        minutesService.publish(id, userId);
        return Result.ok();
    }
}
