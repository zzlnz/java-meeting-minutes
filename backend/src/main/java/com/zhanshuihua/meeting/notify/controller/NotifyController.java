package com.zhanshuihua.meeting.notify.controller;

import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.notify.entity.NotifyMessage;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notify")
@RequiredArgsConstructor
public class NotifyController {

    private final NotifyService notifyService;

    @GetMapping("/list")
    public Result<List<NotifyMessage>> list(@RequestParam Long userId,
                                            @RequestParam(required = false) Integer readFlag,
                                            @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(notifyService.list(userId, readFlag, limit));
    }

    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount(@RequestParam Long userId) {
        return Result.ok(Map.of("count", notifyService.unreadCount(userId)));
    }

    @PostMapping("/{id}/read")
    public Result<Void> read(@PathVariable Long id, @RequestParam Long userId) {
        notifyService.markRead(id, userId);
        return Result.ok();
    }

    @PostMapping("/read-all")
    public Result<Void> readAll(@RequestParam Long userId) {
        notifyService.markAllRead(userId);
        return Result.ok();
    }
}
