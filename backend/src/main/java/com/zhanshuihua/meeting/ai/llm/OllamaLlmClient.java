package com.zhanshuihua.meeting.ai.llm;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地 Ollama 实现：走 /api/chat，强制 JSON 格式。
 * 默认 provider，答辩演示不依赖外网。
 */
@Service
@ConditionalOnProperty(name = "ai.llm.provider", havingValue = "ollama", matchIfMissing = true)
public class OllamaLlmClient implements LlmClient {

    private final AiProperties props;
    private final RestClient restClient;

    public OllamaLlmClient(AiProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        factory.setReadTimeout(props.getLlm().getTimeoutSeconds() * 1000);
        this.restClient = RestClient.builder()
                .baseUrl(props.getLlm().getBaseUrl())
                .requestFactory(factory)
                .build();
    }

    @Override
    public String provider() {
        return "ollama";
    }

    @Override
    public String model() {
        return props.getLlm().getModel();
    }

    @Override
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

    private int toInt(Object o) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        return 0;
    }
}
