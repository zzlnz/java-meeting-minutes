package com.zhanshuihua.meeting.ai.controller;

import com.zhanshuihua.meeting.ai.asr.AsrEngineOptions;
import com.zhanshuihua.meeting.ai.asr.CloudTranscribeService;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiStatusVO;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.service.AiLlmSettingsService;
import com.zhanshuihua.meeting.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 引擎状态：前端用来显示“本地/云端”、大模型名称以及当前语音转写引擎。
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiStatusController {

    private final AiProperties aiProperties;
    private final LlmClient llmClient;
    private final AiLlmSettingsService settingsService;
    private final ObjectProvider<CloudTranscribeService> cloudTranscribeProvider;

    @GetMapping("/status")
    public Result<AiStatusVO> status() {
        AiStatusVO vo = new AiStatusVO();
        vo.setEnabled(aiProperties.isEnabled());
        vo.setProvider(llmClient.provider());
        vo.setModel(llmClient.model());
        vo.setCloud("cloud".equals(llmClient.provider()));
        vo.setApiKeyConfigured(settingsService.get().isApiKeyConfigured());

        CloudTranscribeService cloudAsr = cloudTranscribeProvider.getIfAvailable();
        if (cloudAsr != null) {
            vo.setAsrCloud(cloudAsr.isCloudAsrActive());
            vo.setAsrProvider(cloudAsr.activeAsrProvider());
            vo.setAsrModel(cloudAsr.activeAsrModel());
            vo.setAsrLabel(cloudAsr.activeAsrLabel());
        } else {
            String localProvider = aiProperties.getAsr().getProvider();
            vo.setAsrCloud(false);
            vo.setAsrProvider(localProvider);
            vo.setAsrModel(aiProperties.getAsr().getModel());
            if ("mock".equalsIgnoreCase(localProvider)) {
                vo.setAsrLabel("模拟转写");
            } else if (aiProperties.getAsr().isForceLocal()) {
                String langLabel = AsrEngineOptions.localLanguageLabel(aiProperties.getAsr().getLanguage());
                vo.setAsrLabel(langLabel.isEmpty() ? "本地 Whisper" : "本地 Whisper · " + langLabel);
            } else {
                vo.setAsrLabel("本地 Whisper");
            }
        }
        return Result.ok(vo);
    }
}
