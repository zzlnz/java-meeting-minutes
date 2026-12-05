package com.zhanshuihua.meeting.ai.controller;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiStatusVO;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.util.StringUtils;

/**
 * AI 引擎状态：前端用来显示“本地/云端”和模型名。
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiStatusController {

    private final AiProperties aiProperties;
    private final LlmClient llmClient;

    @GetMapping("/status")
    public Result<AiStatusVO> status() {
        AiStatusVO vo = new AiStatusVO();
        vo.setEnabled(aiProperties.isEnabled());
        vo.setProvider(llmClient.provider());
        vo.setModel(llmClient.model());
        vo.setCloud("cloud".equals(llmClient.provider()));
        vo.setApiKeyConfigured(StringUtils.hasText(aiProperties.getLlm().getApiKey()));
        vo.setAsrProvider(aiProperties.getAsr().getProvider());
        vo.setAsrModel(aiProperties.getAsr().getModel());
        return Result.ok(vo);
    }
}
