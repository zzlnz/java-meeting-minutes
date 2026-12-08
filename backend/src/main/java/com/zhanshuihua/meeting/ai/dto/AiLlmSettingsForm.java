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
    /** 语音转写引擎/语种：16k_zh / 16k_zh-PY / 16k_en / 16k_ca / local_auto / local_zh / local_en / local_yue */
    private String asrEngineType;
}
