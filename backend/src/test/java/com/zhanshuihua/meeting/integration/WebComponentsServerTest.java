package com.zhanshuihua.meeting.integration;

import com.zhanshuihua.meeting.ai.job.AiTaskScheduler;
import com.zhanshuihua.meeting.todo.job.TodoScheduler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 HTTP 端口集成测试：随机端口启动完整内嵌 Tomcat，
 * 用 TestRestTemplate 走真实网络栈，验证 MockMvc 覆盖不到的组件：
 * 1. 原生 @WebServlet（LegacyPingServlet，不经过 DispatcherServlet）；
 * 2. 健康检查三层连通（Tomcat/Spring/MySQL）；
 * 3. 登录 Set-Cookie → 携带 Cookie 恢复会话的完整 HTTP 往返；
 * 4. RequestTraceFilter 在真实响应头写入 X-Trace-Id；
 * 5. 拦截器与自定义 Converter 在真实 HTTP 请求下的行为。
 *
 * 本类所有请求都是只读或被拦截器拒绝的写操作，不产生数据库写入，
 * 因此不需要事务回滚，也不会污染演示数据。
 * 取证写入 target/integration-evidence/web-components.txt。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebComponentsServerTest {

    private static final Path EVIDENCE_DIR = Paths.get("target", "integration-evidence");
    private static final Path EVIDENCE_FILE = EVIDENCE_DIR.resolve("web-components.txt");

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @MockBean
    private AiTaskScheduler aiTaskScheduler;
    @MockBean
    private TodoScheduler todoScheduler;

    @BeforeAll
    static void prepareEvidenceDir() throws IOException {
        Files.createDirectories(EVIDENCE_DIR);
        Files.writeString(EVIDENCE_FILE, "", StandardCharsets.UTF_8);
    }

    /**
     * 默认 SimpleClientHttpRequestFactory 基于 HttpURLConnection，
     * 收到 401 会尝试认证重试并在流式模式下抛 HttpRetryException；
     * 换成 JDK HttpClient 工厂，401 原样返回给断言。
     */
    @BeforeEach
    void useJdkHttpClient() {
        rest.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    @Test
    @DisplayName("原生 @WebServlet：GET /legacy/ping 由 Servlet 容器直接处理")
    void legacyServletRespondsWithoutSpringMvc() {
        ResponseEntity<String> response = rest.getForEntity(url("/legacy/ping"), String.class);
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().contains("legacy servlet ok"));
        assertTrue(response.getBody().contains("sessionId"));
        assertTrue(response.getHeaders().getContentType().toString().contains("application/json"));
        evidence("原生 Servlet", "GET /legacy/ping", response);
    }

    @Test
    @DisplayName("健康检查：Tomcat/Spring/MySQL 三层连通，13 张表可见")
    void healthCheckCoversThreeLayers() {
        ResponseEntity<String> response = rest.getForEntity(url("/api/health"), String.class);
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().contains("\"code\":0"));
        assertTrue(response.getBody().contains("\"db\":13"));
        assertNotNull(response.getHeaders().getFirst("X-Trace-Id"));
        evidence("健康检查", "GET /api/health", response);
    }

    @Test
    @DisplayName("登录 Cookie 往返：Set-Cookie 下发 JSESSIONID，携带后恢复会话")
    void loginSessionCookieRoundTrip() {
        String loginBody = "{\"account\":\"chen\",\"password\":\"123456\"}";
        ResponseEntity<String> login = rest.postForEntity(url("/api/auth/login"),
                new HttpEntity<>(loginBody, jsonHeaders()), String.class);
        assertEquals(200, login.getStatusCode().value());
        assertTrue(login.getBody().contains("\"role\":\"ADMIN\""));

        List<String> setCookies = login.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookies);
        String sessionCookie = setCookies.stream()
                .filter(cookie -> cookie.startsWith("JSESSIONID="))
                .findFirst().orElseThrow();
        assertTrue(setCookies.stream().anyMatch(cookie -> cookie.startsWith("meeting_user_id=1")));

        HttpHeaders headers = jsonHeaders();
        headers.add(HttpHeaders.COOKIE, sessionCookie.split(";")[0]);
        ResponseEntity<String> session = rest.exchange(url("/api/auth/session"),
                HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertEquals(200, session.getStatusCode().value());
        assertTrue(session.getBody().contains("\"account\":\"chen\""));
        evidence("登录", "POST /api/auth/login", login);
        evidence("会话恢复（携带 JSESSIONID）", "GET /api/auth/session", session);

        ResponseEntity<String> wrongPassword = rest.postForEntity(url("/api/auth/login"),
                new HttpEntity<>("{\"account\":\"chen\",\"password\":\"bad\"}", jsonHeaders()), String.class);
        assertEquals(401, wrongPassword.getStatusCode().value());
        evidence("错误密码", "POST /api/auth/login", wrongPassword);
    }

    @Test
    @DisplayName("真实 HTTP 下的拦截器与 Converter：匿名写 400、枚举参数正确转换")
    void interceptorAndConverterOverRealHttp() {
        ResponseEntity<String> anonymous = rest.postForEntity(url("/api/meeting"),
                new HttpEntity<>("{\"title\":\"匿名会议\",\"startTime\":\"2026-12-01 09:00:00\"}", jsonHeaders()),
                String.class);
        assertEquals(400, anonymous.getStatusCode().value());
        assertTrue(anonymous.getBody().contains("缺少操作人身份"));
        evidence("匿名写被拦截", "POST /api/meeting", anonymous);

        ResponseEntity<String> statistics = rest.getForEntity(
                url("/api/statistics/meeting-status?status=published&startDate=2026-11-01&endDate=2026-12-31"),
                String.class);
        assertEquals(200, statistics.getStatusCode().value());
        assertTrue(statistics.getBody().contains("\"code\":0"));
        evidence("枚举 Converter + 日期绑定", "GET /api/statistics/meeting-status?status=published", statistics);

        ResponseEntity<String> notFound = rest.getForEntity(url("/api/meeting/999999"), String.class);
        assertEquals(404, notFound.getStatusCode().value());
        assertTrue(notFound.getBody().contains("会议不存在"));
        evidence("全局异常 404", "GET /api/meeting/999999", notFound);
    }

    private void evidence(String step, String requestLine, ResponseEntity<String> response) {
        StringBuilder text = new StringBuilder();
        text.append("### ").append(step).append(System.lineSeparator());
        text.append(requestLine).append(System.lineSeparator());
        text.append("HTTP ").append(response.getStatusCode().value())
                .append(" | X-Trace-Id=").append(response.getHeaders().getFirst("X-Trace-Id"))
                .append(System.lineSeparator());
        text.append("响应体: ").append(response.getBody()).append(System.lineSeparator())
                .append(System.lineSeparator());
        try {
            Files.writeString(EVIDENCE_FILE, text, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}