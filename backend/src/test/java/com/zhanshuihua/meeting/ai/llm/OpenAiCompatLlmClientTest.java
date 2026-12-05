package com.zhanshuihua.meeting.ai.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@DisplayName("OpenAI 兼容云端 LLM 适配器")
class OpenAiCompatLlmClientTest {

    private static final String URL = "http://cloud.test/v1/chat/completions";

    private final ObjectMapper mapper = new ObjectMapper();
    private AiProperties props;

    @BeforeEach
    void setUp() {
        props = new AiProperties();
        props.getLlm().setProvider("cloud");
        props.getLlm().setBaseUrl("http://cloud.test/v1");
        props.getLlm().setModel("qwen-plus");
        props.getLlm().setApiKey("test-key");
    }

    @Test
    @DisplayName("解析 choices/usage，并带上 Bearer 与 JSON 模式")
    void parsesOpenAiResponse() throws Exception {
        RestClient.Builder builder = builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiCompatLlmClient client = new OpenAiCompatLlmClient(props, builder.build());

        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andExpect(jsonPath("$.model").value("qwen-plus"))
                .andExpect(jsonPath("$.response_format.type").value("json_object"))
                .andRespond(withSuccess(responseBody(), MediaType.APPLICATION_JSON));

        LlmClient.LlmResponse response = client.chat("system", "user");

        assertEquals("测试摘要", mapper.readTree(response.getContent()).get("summary").asText());
        assertEquals(12, response.getPromptTokens());
        assertEquals(7, response.getOutputTokens());
        assertEquals("cloud", client.provider());
        assertEquals("qwen-plus", client.model());
        server.verify();
    }

    @Test
    @DisplayName("端点不支持 response_format 时自动去掉重试")
    void retriesWithoutResponseFormat() throws Exception {
        RestClient.Builder builder = builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiCompatLlmClient client = new OpenAiCompatLlmClient(props, builder.build());

        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.response_format").exists())
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"response_format is not supported\"}}"));
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.response_format").doesNotExist())
                .andRespond(withSuccess(responseBody(), MediaType.APPLICATION_JSON));

        LlmClient.LlmResponse response = client.chat("system", "user");

        assertEquals("测试摘要", mapper.readTree(response.getContent()).get("summary").asText());
        server.verify();
    }

    private RestClient.Builder builder() {
        return RestClient.builder()
                .baseUrl("http://cloud.test/v1")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer test-key");
    }

    private String responseBody() throws Exception {
        Map<String, Object> minutes = Map.of(
                "summary", "测试摘要",
                "topics", List.of(),
                "decisions", List.of(),
                "todos", List.of(),
                "conflicts", List.of());
        Map<String, Object> response = Map.of(
                "choices", List.of(Map.of("message", Map.of("content", mapper.writeValueAsString(minutes)))),
                "usage", Map.of("prompt_tokens", 12, "completion_tokens", 7));
        return mapper.writeValueAsString(response);
    }
}
