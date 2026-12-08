package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * 语音转写引擎连通性/环境测试结果。
 */
@Data
public class AiAsrTestVO {

    private boolean success;
    private String message;
    private String provider;
    private String engineType;
    private String label;
    private long latencyMs;
    private String detail;
}
