package com.zhanshuihua.meeting.ai.llm;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import lombok.Getter;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ollama /api/chat 调用封装。只负责“把话问出去、把 JSON 拿回来”，
 * 不做任何业务判断，方便后面换模型或换云服务。
 */
@Service
public class LlmClient {

    private final AiProperties props;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final RestClient restClient;

    public LlmClient(AiProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        factory.setReadTimeout(props.getLlm().getTimeoutSeconds() * 1000);
        this.restClient = RestClient.builder()
                .baseUrl(props.getLlm().getBaseUrl())
                .requestFactory(factory)
                .build();
    }

    @Getter
    public static class LlmResponse {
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

    public LlmResponse chat(String systemPrompt, String userPrompt) {
        if (!props.isEnabled()) {
            throw new BizException("AI 功能已关闭（ai.enabled=false），请手动填写纪要");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.getLlm().getModel());
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        body.put("stream", false);
        body.put("think", false);
        body.put("format", "json");
        body.put("options", Map.of(
                "temperature", props.getLlm().getTemperature(),
                "num_ctx", props.getLlm().getNumCtx()
        ));

        long start = System.currentTimeMillis();
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = restClient.post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);

            if (resp == null || resp.get("message") == null) {
                throw new BizException("模型返回为空");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) resp.get("message");
            String content = String.valueOf(message.getOrDefault("content", ""));
            int promptTokens = toInt(resp.get("prompt_eval_count"));
            int outputTokens = toInt(resp.get("eval_count"));
            return new LlmResponse(stripFence(content), promptTokens, outputTokens,
                    System.currentTimeMillis() - start);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("调用本地模型失败：" + e.getMessage()
                    + "（请确认 Ollama 已启动且已 pull " + props.getLlm().getModel() + "）");
        }
    }

    public <T> T chatJson(String systemPrompt, String userPrompt, Class<T> type) {
        LlmResponse resp = chat(systemPrompt, userPrompt);
        try {
            return mapper.readValue(resp.getContent(), type);
        } catch (Exception e) {
            throw new BizException("模型输出不是合法 JSON：" + e.getMessage());
        }
    }

    private int toInt(Object o) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        return 0;
    }

    /** 有些模型即使 format=json 也会套 ```json 围栏，这里兜底剥掉 */
    private String stripFence(String content) {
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
}
