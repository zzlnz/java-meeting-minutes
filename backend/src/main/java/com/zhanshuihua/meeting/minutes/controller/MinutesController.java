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

/**
 * 会议纪要接口。
 * 所有写操作都通过 query 参数 userId 标识操作人（演示级会话方案），
 * 纪要发布后才会同步生成/更新待办并发送通知。
 */
@RestController
@RequestMapping("/api/minutes")
@RequiredArgsConstructor
public class MinutesController {

    private final MinutesService minutesService;
    private final MinutesSummaryAiService minutesSummaryAiService;

    /** 按纪要 ID 查询详情 */
    @GetMapping("/{id}")
    public Result<MeetingMinutes> get(@PathVariable Long id) {
        return Result.ok(minutesService.get(id));
    }

    /** 查询某场会议的最新一版纪要 */
    @GetMapping("/meeting/{meetingId}/latest")
    public Result<MeetingMinutes> latest(@PathVariable Long meetingId) {
        return Result.ok(minutesService.latest(meetingId));
    }

    /** 查询某场会议的全部历史版本（每次保存留痕） */
    @GetMapping("/meeting/{meetingId}/versions")
    public Result<List<MeetingMinutes>> versions(@PathVariable Long meetingId) {
        return Result.ok(minutesService.versions(meetingId));
    }

    /**
     * 手动纪要编辑器专用：根据用户粘贴的摘要/文字生成议题、决策、待办候选。
     * 注意：本接口只返回草稿，不落库、不生成待办；用户在页面确认后再随纪要保存。
     */
    @PostMapping("/ai/extract")
    public Result<MinutesExtractResult> extract(@RequestBody @Valid MinutesAiExtractForm form,
                                                @RequestParam Long userId) {
        // 权限校验：非参会人/无权限用户不允许调用 AI 抽取
        minutesService.assertCanExtract(form.getMeetingId(), userId);
        return Result.ok(minutesSummaryAiService.extract(form.getMeetingId(), form.getSummary()));
    }

    /** 新建手动纪要（草稿态） */
    @PostMapping
    public Result<Long> create(@RequestBody @Valid MinutesForm form,
                               @RequestParam Long userId) {
        return Result.ok(minutesService.createManual(form, userId));
    }

    /** 更新纪要内容；保存后产生新版本 */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody @Valid MinutesForm form,
                               @RequestParam Long userId) {
        minutesService.update(id, form, userId);
        return Result.ok();
    }

    /** 发布纪要：发布后同步待办、通知参会人 */
    @PostMapping("/{id}/publish")
    public Result<Void> publish(@PathVariable Long id,
                                @RequestParam Long userId) {
        minutesService.publish(id, userId);
        return Result.ok();
    }
}
