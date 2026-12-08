package com.zhanshuihua.meeting.ai.controller;

import com.zhanshuihua.meeting.ai.dto.AiAsrTestVO;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsForm;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsVO;
import com.zhanshuihua.meeting.ai.dto.AiLlmTestVO;
import com.zhanshuihua.meeting.ai.service.AiLlmSettingsService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.Result;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 引擎设置：读取、保存并即时切换本地/云端，Key 只写不读。
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiSettingsController {

    private final AiLlmSettingsService settingsService;

    @GetMapping("/settings")
    public Result<AiLlmSettingsVO> get() {
        return Result.ok(settingsService.get());
    }

    @PutMapping("/settings")
    public Result<AiLlmSettingsVO> save(@RequestBody AiLlmSettingsForm form,
                                        HttpSession session,
                                        @RequestParam(value = "operatorId", required = false) Long operatorId) {
        return Result.ok(settingsService.save(form, resolveOperator(session, operatorId)));
    }

    @PostMapping("/settings/test")
    public Result<AiLlmTestVO> test(@RequestBody AiLlmSettingsForm form,
                                    HttpSession session,
                                    @RequestParam(value = "operatorId", required = false) Long operatorId) {
        return Result.ok(settingsService.test(form, resolveOperator(session, operatorId)));
    }

    @PostMapping("/settings/test-asr")
    public Result<AiAsrTestVO> testAsr(@RequestBody(required = false) AiLlmSettingsForm form,
                                       HttpSession session,
                                       @RequestParam(value = "operatorId", required = false) Long operatorId) {
        return Result.ok(settingsService.testAsr(form, resolveOperator(session, operatorId)));
    }

    /**
     * 优先用登录会话；服务重启后 HttpSession 会丢，此时退回演示模式的 operatorId。
     * 生产环境应只保留会话/Token 分支。
     */
    private Long resolveOperator(HttpSession session, Long fallback) {
        Object userId = session.getAttribute("loginUserId");
        if (userId instanceof Number number) {
            return number.longValue();
        }
        if (fallback != null) {
            return fallback;
        }
        throw new BizException(401, "登录会话已失效，请重新登录");
    }
}
