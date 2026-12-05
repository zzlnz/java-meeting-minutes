package com.zhanshuihua.meeting.ai.llm;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云端 OpenAI 兼容实现：/chat/completions。
 * 适配阿里云百炼、DeepSeek、火山方舟等提供 OpenAI 兼容端点的服务。
 * 只替换“生成纪要”的模型调用，ASR 仍走本地 Whisper。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "ai.llm.provider", havingValue = "cloud")
public class OpenAiCompatLlmClient implements LlmClient {

    private final AiProperties props;
    private final RestClient restClient;

    public OpenAiCompatLlmClient(AiProperties props) {
        this(props, buildClient(props));
    }

    OpenAiCompatLlmClient(AiProperties props, RestClient restClient) {
        this.props = props;
        this.restClient = restClient;
    }

    private static RestClient buildClient(AiProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        factory.setReadTimeout(props.getLlm().getTimeoutSeconds() * 1000);

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(normalizeBaseUrl(props.getLlm().getBaseUrl()))
                .requestFactory(factory);
        if (StringUtils.hasText(props.getLlm().getApiKey())) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.getLlm().getApiKey().trim());
        }
        return builder.build();
    }

    @Override
    public String provider() {
        return "cloud";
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
        body.put("temperature", props.getLlm().getTemperature());
        if (props.getLlm().isJsonMode()) {
            body.put("response_format", Map.of("type", "json_object"));
        }

        long start = System.currentTimeMillis();
        Map<String, Object> resp;
        try {
            resp = post(body);
        } catch (RestClientResponseException e) {
            // 部分兼容端点不支持 response_format，去掉后重试一次
            if (props.getLlm().isJsonMode() && e.getStatusCode().value() == 400
                    && isJsonModeUnsupported(e.getResponseBodyAsString())) {
                log.warn("云端模型不支持 response_format，去掉后重试一次");
                body.remove("response_format");
                try {
                    resp = post(body);
                } catch (RestClientResponseException retryError) {
                    throw mapError(retryError);
                }
            } else {
                throw mapError(e);
            }
        } catch (ResourceAccessException e) {
            throw new BizException("连接云端模型失败：" + e.getMessage()
                    + "（请检查 ai.llm.base-url 与网络）");
        }

        return new LlmResponse(stripFence(extractContent(resp)),
                usageInt(resp, "prompt_tokens"),
                usageInt(resp, "completion_tokens"),
                System.currentTimeMillis() - start);
    }

    private Map<String, Object> post(Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        Map<String, Object> resp = restClient.post()
                .uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);
        if (resp == null) {
            throw new BizException("云端模型返回为空");
        }
        return resp;
    }

    private String extractContent(Map<String, Object> resp) {
        Object choicesObj = resp.get("choices");
        if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
            throw new BizException("云端模型返回为空：缺少 choices");
        }
        Object first = choices.get(0);
        if (!(first instanceof Map<?, ?> choice)) {
            throw new BizException("云端模型返回格式异常：choices[0]");
        }
        Object messageObj = choice.get("message");
        if (!(messageObj instanceof Map<?, ?> message)) {
            throw new BizException("云端模型返回为空：缺少 message");
        }

        Object contentObj = message.get("content");
        String content = "";
        if (contentObj instanceof List<?> parts) {
            StringBuilder sb = new StringBuilder();
            for (Object part : parts) {
                if (part instanceof Map<?, ?> p && p.get("text") != null) {
                    sb.append(p.get("text"));
                }
            }
            content = sb.toString();
        } else if (contentObj != null) {
            content = String.valueOf(contentObj);
        }
        if (!StringUtils.hasText(content)) {
            throw new BizException("云端模型返回内容为空");
        }
        return content;
    }

    private int usageInt(Map<String, Object> resp, String key) {
        Object usageObj = resp.get("usage");
        if (!(usageObj instanceof Map<?, ?> usage)) {
            return 0;
        }
        Object v = usage.get(key);
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return v == null ? 0 : Integer.parseInt(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private BizException mapError(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String detail = tail(e.getResponseBodyAsString(), 300);
        if (status == 401 || status == 403) {
            return new BizException("云端模型鉴权失败（HTTP " + status + "），请检查 ai.llm.api-key");
        }
        if (status == 429) {
            return new BizException("云端模型限流（HTTP 429），请稍后重试或换模型");
        }
        if (status >= 500) {
            return new BizException("云端模型服务异常（HTTP " + status + "）：" + detail);
        }
        return new BizException("云端模型调用失败（HTTP " + status + "）：" + detail);
    }

    private boolean isJsonModeUnsupported(String body) {
        String s = body == null ? "" : body.toLowerCase();
        return s.contains("response_format") || s.contains("response format") || s.contains("json_object");
    }

    private static String normalizeBaseUrl(String url) {
        String s = url == null ? "" : url.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private String tail(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(s.length() - max);
    }
}
