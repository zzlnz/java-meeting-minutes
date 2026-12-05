package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * AI 设置保存/测试连接入参。apiKey 留空表示沿用已保存的 Key。
 */
@Data
public class AiLlmSettingsForm {

    private String provider;
    private String localBaseUrl;
    private String localModel;
    private String cloudBaseUrl;
    private String cloudModel;
    private String apiKey;
    private Boolean jsonMode;
    private Boolean clearApiKey;
}
