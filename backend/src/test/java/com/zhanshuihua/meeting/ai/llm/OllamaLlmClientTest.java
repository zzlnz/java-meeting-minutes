package com.zhanshuihua.meeting.ai.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("OllamaLlmClient 兼容性与默认模型测试")
class OllamaLlmClientTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("模型不支持 think 参数返回 400 时自动去掉 think 重试成功")
    void retriesWithoutThinkWhenUnsupported() throws Exception {
        List<Map<String, Object>> requests = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            @SuppressWarnings("unchecked")
            Map<String, Object> reqMap = mapper.readValue(reqBytes, Map.class);
            requests.add(reqMap);
            byte[] respBytes;
            int status;
            if (reqMap.containsKey("think")) {
                status = 400;
                respBytes = "{\"error\":\"\\\"MiniCPM5-15B-A2.5B\\\" does not support thinking\"}"
                        .getBytes(StandardCharsets.UTF_8);
            } else {
                status = 200;
                respBytes = "{\"message\":{\"content\":\"{\\\"ok\\\":true}\"},\"prompt_eval_count\":10,\"eval_count\":5}"
                        .getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, respBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(respBytes);
            }
        });
        server.start();
        try {
            AiProperties props = new AiProperties();
            props.getLlm().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            OllamaLlmClient client = new OllamaLlmClient(props);

            assertEquals("MiniCPM5-15B-A2.5B", client.model());
            LlmClient.LlmResponse response = client.chat("system", "user");

            assertEquals("{\"ok\":true}", response.getContent());
            assertEquals(10, response.getPromptTokens());
            assertEquals(5, response.getOutputTokens());
            assertEquals(2, requests.size());
            assertTrue(requests.get(0).containsKey("think"));
            assertFalse(requests.get(1).containsKey("think"));
        } finally {
            server.stop(0);
        }
    }
}
