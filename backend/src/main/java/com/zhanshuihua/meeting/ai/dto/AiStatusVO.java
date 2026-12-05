package com.zhanshuihua.meeting.ai.dto;

import lombok.Data;

/**
 * 前端展示用：当前 AI 引擎状态，不暴露 API Key。
 */
@Data
public class AiStatusVO {

    private boolean enabled;
    private String provider;
    private String model;
    private boolean cloud;
    private String asrProvider;
    private String asrModel;
}
