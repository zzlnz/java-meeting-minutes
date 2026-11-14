package com.zhanshuihua.meeting.common;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;

    @GetMapping("/recent")
    public Result<List<OperationLog>> recent(@RequestParam(defaultValue = "20") int limit) {
        return Result.ok(auditService.recent(limit));
    }
}
