package com.zhanshuihua.meeting.ai.llm;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.common.BizException;
import lombok.Getter;

/**
 * LLM 适配器：上层只关心“问一句、拿 JSON”，
 * 不关心背后是本地 Ollama 还是云端 OpenAI 兼容接口。
 */
public interface LlmClient {

    LlmResponse chat(String systemPrompt, String userPrompt);

    /** ollama / cloud，用于状态展示与日志 */
    String provider();

    /** 当前实际调用的模型名 */
    String model();

    default <T> T chatJson(String systemPrompt, String userPrompt, Class<T> type) {
        LlmResponse resp = chat(systemPrompt, userPrompt);
        try {
            return Json.MAPPER.readValue(resp.getContent(), type);
        } catch (Exception e) {
            throw new BizException("模型输出不是合法 JSON：" + e.getMessage());
        }
    }

    /** 有些模型即使要求 JSON 也会套 ```json 围栏，这里兜底剥掉 */
    default String stripFence(String content) {
        String s = content == null ? "" : content.trim();
        if (s.startsWith("```")) {
            int firstNewline = s.indexOf('\n');
            int lastFence = s.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                s = s.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return s;
    }

    @Getter
    class LlmResponse {
        private final String content;
        private final int promptTokens;
        private final int outputTokens;
        private final long latencyMs;

        public LlmResponse(String content, int promptTokens, int outputTokens, long latencyMs) {
            this.content = content;
            this.promptTokens = promptTokens;
            this.outputTokens = outputTokens;
            this.latencyMs = latencyMs;
        }
    }

    final class Json {
        private Json() {
        }

        static final ObjectMapper MAPPER = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }
}
