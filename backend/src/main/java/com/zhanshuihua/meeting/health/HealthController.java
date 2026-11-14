package com.zhanshuihua.meeting.health;

import com.zhanshuihua.meeting.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查：确认 Tomcat、Spring、MySQL 三层都通。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class HealthController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("app", "meeting-ai");
        data.put("time", LocalDateTime.now().toString());
        data.put("db", jdbcTemplate.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='meeting_ai'", Integer.class));
        return Result.ok(data);
    }
}
