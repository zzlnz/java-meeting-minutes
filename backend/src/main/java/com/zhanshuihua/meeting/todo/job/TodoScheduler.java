package com.zhanshuihua.meeting.todo.job;

import com.zhanshuihua.meeting.todo.service.TodoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每天 09:00 扫描逾期待办并发提醒。答辩时可以手动调 /api/todo/scan-overdue 演示。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TodoScheduler {

    private final TodoService todoService;

    @Scheduled(cron = "0 0 9 * * ?")
    public void scanOverdue() {
        int count = todoService.scanOverdue();
        log.info("逾期待办扫描完成，处理 {} 条", count);
    }
}
