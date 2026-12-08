package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * 前端 AI 设置弹窗读取的配置。API Key 永远不回显原文，只返回掩码。
 */
@Data
public class AiLlmSettingsVO {

    private String provider;
    private String localBaseUrl;
    private String localModel;
    private String cloudBaseUrl;
    private String cloudModel;
    private boolean jsonMode;
    private boolean apiKeyConfigured;
    private String apiKeyMasked;
    private String updatedAt;
    private String asrEngineType;
}
