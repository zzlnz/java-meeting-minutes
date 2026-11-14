package com.zhanshuihua.meeting.ai.pipeline;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ASR 领域术语纠错。
 *
 * 本地 whisper 对中文同音字容易听错（联调→连条、待办→代办、鉴权→健全、王五→皇5）。
 * 这里用会议场景的高频词表做确定性替换，替换后再交给大模型，避免错字被模型继续放大。
 * 词表只覆盖“会议 + 研发”语境，后续可外置到配置。
 */
@Component
public class TranscriptCorrector {

    private static final Map<String, String> RULES = new LinkedHashMap<>();

    static {
        RULES.put("登录健全", "登录鉴权");
        RULES.put("健全统一", "鉴权统一");
        RULES.put("测试用力", "测试用例");
        RULES.put("连条", "联调");
        RULES.put("代办模块", "待办模块");
        RULES.put("代办事项", "待办事项");
        RULES.put("皇5", "王五");
        RULES.put("统一统一", "统一");
    }

    public String correct(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = text;
        for (Map.Entry<String, String> rule : RULES.entrySet()) {
            result = result.replace(rule.getKey(), rule.getValue());
        }
        return result;
    }
}
