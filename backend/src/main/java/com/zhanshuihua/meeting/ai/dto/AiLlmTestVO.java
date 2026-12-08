package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * 测试连接结果：失败也返回 code=0，由前端展示绿色/红色提示。
 */
@Data
public class AiLlmTestVO {

    private boolean success;
    private String message;
    private String provider;
    private String model;
    private long latencyMs;
    private int promptTokens;
    private int outputTokens;
    private String sample;
    private AiAsrTestVO asr;
}
