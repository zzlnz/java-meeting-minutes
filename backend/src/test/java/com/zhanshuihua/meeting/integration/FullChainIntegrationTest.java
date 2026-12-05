package com.zhanshuihua.meeting.integration;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.job.AiTaskScheduler;
import com.zhanshuihua.meeting.ai.pipeline.TodoDraft;
import com.zhanshuihua.meeting.common.OperationLog;
import com.zhanshuihua.meeting.common.mapper.OperationLogMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.notify.entity.NotifyMessage;
import com.zhanshuihua.meeting.notify.mapper.NotifyMessageMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.todo.entity.TodoItem;
import com.zhanshuihua.meeting.todo.job.TodoScheduler;
import com.zhanshuihua.meeting.todo.mapper.TodoItemMapper;
import com.zhanshuihua.meeting.todo.service.TodoService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 全链路集成测试：真实 Spring 容器 + 真实本地 MySQL（meeting_ai）。
 *
 * 与单元测试（Mockito 隔离依赖）不同，这里让请求完整穿过
 * Filter → Interceptor → Controller → Service → Mapper → MySQL，
 * 验证跨层协作与业务不变量：
 * 1. 手动业务主线：登录 → 建会 → 开始/结束 → 写纪要 → 派发 → 执行 → 发布；
 * 2. AI 只产草稿：source=AI 的待办必须人工确认派发后才通知负责人；
 * 3. 已发布纪要/会议只读；
 * 4. 通知幂等（唯一索引 uk_user_type_biz）；
 * 5. 批量派发原子性：任一条失败整批回滚；
 * 6. 拦截器、类型转换、全局异常等 Web 组件行为。
 *
 * 类级 @Transactional 让每个用例结束后整体回滚，不污染演示数据；
 * 批量派发原子性用例需要观察“真实回滚”，单独用 NOT_SUPPORTED 挂起测试事务，
 * 并在 finally 中清理自己创建的数据。
 * 两个定时任务用 @MockBean 替换，避免测试期间触发 ASR/逾期扫描。
 *
 * 取证：每个请求/响应与关键数据库行写入 target/integration-evidence/full-chain.txt，
 * 供实验报告附录引用（构建产物目录，不进入 Git）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FullChainIntegrationTest {

    private static final Path EVIDENCE_DIR = Paths.get("target", "integration-evidence");
    private static final Path EVIDENCE_FILE = EVIDENCE_DIR.resolve("full-chain.txt");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MeetingMapper meetingMapper;
    @Autowired
    private MeetingMinutesMapper minutesMapper;
    @Autowired
    private TodoItemMapper todoMapper;
    @Autowired
    private NotifyMessageMapper notifyMapper;
    @Autowired
    private OperationLogMapper operationLogMapper;
    @Autowired
    private TodoService todoService;
    @Autowired
    private NotifyService notifyService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private AiTaskScheduler aiTaskScheduler;
    @MockBean
    private TodoScheduler todoScheduler;

    @BeforeAll
    static void prepareEvidenceDir() throws IOException {
        Files.createDirectories(EVIDENCE_DIR);
        Files.writeString(EVIDENCE_FILE, "", StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    // 用例 1：手动业务主线全链路
    // ------------------------------------------------------------------

    @Test
    @DisplayName("全链路：登录→建会→结束→手动纪要→派发→执行→发布，已发布只读")
    void manualBusinessFullChain() throws Exception {
        evidence("========== 用例 1：手动业务主线全链路 ==========");

        // 1. 登录：Session + Cookie + 链路追踪头
        String loginBody = "{\"account\":\"chen\",\"password\":\"123456\"}";
        MvcResult login = call("1 登录", "POST /api/auth/login", loginBody,
                post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody));
        assertEquals(200, login.getResponse().getStatus());
        assertEquals("1", login.getResponse().getCookie("meeting_user_id").getValue());
        String traceId = login.getResponse().getHeader("X-Trace-Id");
        assertNotNull(traceId);
        assertEquals(12, traceId.length());
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session);
        assertEquals(1L, session.getAttribute("loginUserId"));
        assertEquals("陈志强", session.getAttribute("loginUserName"));

        // 2. 创建会议（组织者 chen=1，参会人 张三=2、王五=4）
        Map<String, Object> meetingForm = new LinkedHashMap<>();
        meetingForm.put("title", "集成测试·全链路验证会");
        meetingForm.put("deptId", 7);
        meetingForm.put("startTime", "2026-12-01 09:00:00");
        meetingForm.put("location", "线上会议室");
        meetingForm.put("templateType", "REVIEW");
        meetingForm.put("participantIds", List.of(2, 4));
        String meetingBody = objectMapper.writeValueAsString(meetingForm);
        MvcResult created = call("2 创建会议", "POST /api/meeting?organizerId=1", meetingBody,
                post("/api/meeting").param("organizerId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(meetingBody));
        assertEquals(200, created.getResponse().getStatus());
        long meetingId = dataId(created);
        Meeting meeting = meetingMapper.selectById(meetingId);
        assertEquals("DRAFT", meeting.getStatus());
        assertEquals(1L, meeting.getOrganizerId());
        dbEvidence("meeting 新建", meeting);

        // 3. 开始 → 结束会议：结束时间落库，给组织者与参会人发 MEETING_FINISHED
        call("3a 开始会议", "POST /api/meeting/" + meetingId + "/status?status=ONGOING&operatorId=1", null,
                post("/api/meeting/" + meetingId + "/status")
                        .param("status", "ONGOING").param("operatorId", "1").session(session));
        MvcResult finished = call("3b 结束会议",
                "POST /api/meeting/" + meetingId + "/status?status=FINISHED&operatorId=1", null,
                post("/api/meeting/" + meetingId + "/status")
                        .param("status", "FINISHED").param("operatorId", "1").session(session));
        assertEquals(200, finished.getResponse().getStatus());
        meeting = meetingMapper.selectById(meetingId);
        assertEquals("FINISHED", meeting.getStatus());
        assertNotNull(meeting.getEndTime());
        for (long uid : new long[]{1, 2, 4}) {
            assertEquals(1, notifyCount(uid, "MEETING_FINISHED", meetingId));
        }
        dbEvidence("meeting 已结束", meeting);

        // 4. 手动写纪要（含 2 条待办草稿）：纪要 DRAFT，会议进入 MINUTES_PENDING
        String topics = objectMapper.writeValueAsString(List.of(
                Map.of("title", "联调排期", "conclusion", "12 月 5 日前完成接口联调")));
        String decisions = objectMapper.writeValueAsString(List.of(
                Map.of("content", "派发采用条件更新防止并发重复", "quote", "只有 DRAFT 状态可以派发")));
        String todos = objectMapper.writeValueAsString(List.of(
                Map.of("content", "完成接口联调", "assigneeId", 2,
                        "dueTime", "2026-12-05 18:00:00", "priority", "HIGH"),
                Map.of("content", "整理测试用例", "assigneeId", 4,
                        "dueTime", "2026-12-06 18:00:00", "priority", "NORMAL")));
        Map<String, Object> minutesForm = new LinkedHashMap<>();
        minutesForm.put("meetingId", meetingId);
        minutesForm.put("summary", "本次会议确认联调排期与测试分工，形成两条待办。");
        minutesForm.put("topics", topics);
        minutesForm.put("decisions", decisions);
        minutesForm.put("todos", todos);
        String minutesBody = objectMapper.writeValueAsString(minutesForm);
        MvcResult minutesCreated = call("4 保存手动纪要", "POST /api/minutes?userId=1", minutesBody,
                post("/api/minutes").param("userId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(minutesBody));
        assertEquals(200, minutesCreated.getResponse().getStatus());
        long minutesId = dataId(minutesCreated);
        MeetingMinutes minutes = minutesMapper.selectById(minutesId);
        assertEquals("MANUAL", minutes.getSource());
        assertEquals("DRAFT", minutes.getConfirmStatus());
        assertEquals(1, minutes.getVersion());
        assertEquals("MINUTES_PENDING", meetingMapper.selectById(meetingId).getStatus());
        dbEvidence("meeting_minutes 草稿", minutes);

        List<TodoItem> drafts = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getMinutesId, minutesId).orderByAsc(TodoItem::getId));
        assertEquals(2, drafts.size());
        long todo1 = drafts.get(0).getId();
        long todo2 = drafts.get(1).getId();
        for (TodoItem draft : drafts) {
            assertEquals("MANUAL", draft.getSource());
            assertEquals("DRAFT", draft.getDispatchStatus());
            assertEquals("PENDING", draft.getStatus());
            assertEquals(0, draft.getNeedReview());
        }
        // 草稿阶段不允许给负责人发通知
        assertEquals(0, notifyCount(2L, "TODO_ASSIGNED", todo1));
        assertEquals(0, notifyCount(4L, "TODO_ASSIGNED", todo2));
        dbEvidence("todo_item 草稿 1", drafts.get(0));
        dbEvidence("todo_item 草稿 2", drafts.get(1));

        // 5. 确认派发待办 1：DRAFT→DISPATCHED，负责人收到站内信，审计落库
        String dispatchBody = "{\"assigneeId\":2,\"dueTime\":\"2026-12-05 18:00:00\"}";
        MvcResult dispatched = call("5 确认派发待办 1",
                "POST /api/todo/" + todo1 + "/dispatch?operatorId=1", dispatchBody,
                post("/api/todo/" + todo1 + "/dispatch").param("operatorId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(dispatchBody));
        assertEquals(200, dispatched.getResponse().getStatus());
        TodoItem dispatchedTodo = todoMapper.selectById(todo1);
        assertEquals("DISPATCHED", dispatchedTodo.getDispatchStatus());
        assertEquals(1L, dispatchedTodo.getDispatcherId());
        assertNotNull(dispatchedTodo.getDispatchedAt());
        assertEquals(1, notifyCount(2L, "TODO_ASSIGNED", todo1));
        assertEquals(1, auditCount("TODO", "DISPATCH", todo1));
        dbEvidence("todo_item 已派发", dispatchedTodo);

        // 6. 负责人本人执行：接单 → 开始 → 完成
        for (String status : new String[]{"ACCEPTED", "DOING", "DONE"}) {
            MvcResult step = call("6 执行待办 1：" + status,
                    "POST /api/todo/" + todo1 + "/status?status=" + status + "&operatorId=2", null,
                    post("/api/todo/" + todo1 + "/status")
                            .param("status", status).param("operatorId", "2").session(session));
            assertEquals(200, step.getResponse().getStatus());
        }
        TodoItem doneTodo = todoMapper.selectById(todo1);
        assertEquals("DONE", doneTodo.getStatus());
        assertNotNull(doneTodo.getDoneAt());
        assertEquals(3, auditCount("TODO", "STATUS", todo1));
        dbEvidence("todo_item 已完成", doneTodo);

        // 7. 派发待办 2（负责人 王五=4）
        call("7 确认派发待办 2", "POST /api/todo/" + todo2 + "/dispatch?operatorId=1",
                "{\"assigneeId\":4,\"dueTime\":\"2026-12-06 18:00:00\"}",
                post("/api/todo/" + todo2 + "/dispatch").param("operatorId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":4,\"dueTime\":\"2026-12-06 18:00:00\"}"));
        assertEquals(1, notifyCount(4L, "TODO_ASSIGNED", todo2));

        // 8. 发布纪要：纪要 PUBLISHED、会议 PUBLISHED、组织者与参会人收到发布回执
        MvcResult published = call("8 发布纪要", "POST /api/minutes/" + minutesId + "/publish?userId=1", null,
                post("/api/minutes/" + minutesId + "/publish").param("userId", "1").session(session));
        assertEquals(200, published.getResponse().getStatus());
        minutes = minutesMapper.selectById(minutesId);
        assertEquals("PUBLISHED", minutes.getConfirmStatus());
        assertEquals(1L, minutes.getPublishedBy());
        assertNotNull(minutes.getPublishedAt());
        assertEquals("PUBLISHED", meetingMapper.selectById(meetingId).getStatus());
        for (long uid : new long[]{1, 2, 4}) {
            assertEquals(1, notifyCount(uid, "MINUTES_PUBLISHED", minutesId));
        }
        assertEquals(1, auditCount("MINUTES", "PUBLISH", minutesId));
        dbEvidence("meeting_minutes 已发布", minutes);

        // 9. 站内信查询与已读标记
        MvcResult notifyList = call("9a 查询张三的站内信", "GET /api/notify/list?userId=2&limit=50", null,
                get("/api/notify/list").param("userId", "2").param("limit", "50").session(session));
        assertEquals(200, notifyList.getResponse().getStatus());
        long assignedNotifyId = objectMapper.readTree(body(notifyList)).path("data").findValues("id").stream()
                .mapToLong(node -> node.asLong()).findFirst().orElseThrow();
        call("9b 标记已读", "POST /api/notify/" + assignedNotifyId + "/read?userId=2", null,
                post("/api/notify/" + assignedNotifyId + "/read").param("userId", "2").session(session));
        assertEquals(1, notifyMapper.selectById(assignedNotifyId).getReadFlag());

        // 10. 负向：重复派发 409、非负责人执行 403、已发布纪要/会议只读
        MvcResult dup = call("10a 重复派发待办 1", "POST /api/todo/" + todo1 + "/dispatch?operatorId=1",
                dispatchBody,
                post("/api/todo/" + todo1 + "/dispatch").param("operatorId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(dispatchBody));
        assertEquals(409, dup.getResponse().getStatus());
        assertTrue(body(dup).contains("已派发"));

        MvcResult stranger = call("10b 非负责人接单待办 2",
                "POST /api/todo/" + todo2 + "/status?status=ACCEPTED&operatorId=2", null,
                post("/api/todo/" + todo2 + "/status")
                        .param("status", "ACCEPTED").param("operatorId", "2").session(session));
        assertEquals(403, stranger.getResponse().getStatus());

        MvcResult editPublished = call("10c 修改已发布纪要", "PUT /api/minutes/" + minutesId + "?userId=1",
                "{\"summary\":\"试图修改已发布纪要\"}",
                put("/api/minutes/" + minutesId).param("userId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"summary\":\"试图修改已发布纪要\"}"));
        assertEquals(400, editPublished.getResponse().getStatus());
        assertTrue(body(editPublished).contains("已发布的纪要不能再改"));

        MvcResult editMeeting = call("10d 修改已发布会议", "PUT /api/meeting/" + meetingId + "?userId=1",
                meetingBody,
                put("/api/meeting/" + meetingId).param("userId", "1").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(meetingBody));
        assertEquals(403, editMeeting.getResponse().getStatus());

        // 11. 会话恢复与审计抽查（只读断言放在负向用例之后）
        MvcResult sessionCheck = call("11a 会话恢复", "GET /api/auth/session", null,
                get("/api/auth/session").session(session));
        assertEquals(200, sessionCheck.getResponse().getStatus());
        assertTrue(body(sessionCheck).contains("\"account\":\"chen\""));
        assertTrue(auditCount("MINUTES", "CREATE", minutesId) >= 1);
        assertTrue(auditCount("TODO", "CREATE", todo1) >= 1);
        evidence("用例 1 通过：全链路正向 + 4 项负向约束全部成立");
    }

    // ------------------------------------------------------------------
    // 用例 2：AI 草稿必须人工确认（闸门前的状态与通知）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("AI 只产草稿：need_review=1、DRAFT、不通知负责人、不能直接改执行状态")
    void aiDraftRequiresHumanConfirmation() throws Exception {
        evidence("========== 用例 2：AI 草稿人工闸门 ==========");
        List<TodoDraft> drafts = List.of(
                aiDraft("输出联调接口文档", 2L, new BigDecimal("0.86")),
                aiDraft("补充回归测试用例", 4L, new BigDecimal("0.72")));
        int count = todoService.createAiTodos(1L, 1L, drafts, 1L);
        assertEquals(2, count);

        List<TodoItem> aiTodos = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getSource, "AI").eq(TodoItem::getMinutesId, 1L)
                .orderByDesc(TodoItem::getId).last("limit 2"));
        for (TodoItem todo : aiTodos) {
            assertEquals("DRAFT", todo.getDispatchStatus());
            assertEquals("PENDING", todo.getStatus());
            assertEquals(1, todo.getNeedReview());
            assertNotNull(todo.getConfidence());
            assertNotNull(todo.getSourceQuote());
            assertEquals(0, notifyCount(todo.getAssigneeId(), "TODO_ASSIGNED", todo.getId()));
            dbEvidence("AI 待办草稿", todo);
        }
        assertEquals(1, auditCount("TODO", "AI_CREATE", 1L));

        // 负向：草稿不能跳过派发直接接单
        MvcResult rejected = call("草稿直接接单被拒",
                "POST /api/todo/" + aiTodos.get(0).getId() + "/status?status=ACCEPTED&operatorId=2", null,
                post("/api/todo/" + aiTodos.get(0).getId() + "/status")
                        .param("status", "ACCEPTED").param("operatorId", "2"));
        assertEquals(409, rejected.getResponse().getStatus());
        assertTrue(body(rejected).contains("请先确认派发"));
        evidence("用例 2 通过：AI 草稿停留在人工闸门之前");
    }

    // ------------------------------------------------------------------
    // 用例 3：AI 草稿经人工派发后才通知
    // ------------------------------------------------------------------

    @Test
    @DisplayName("AI 草稿人工派发后：DISPATCHED、need_review=0、负责人收到站内信")
    void aiDraftDispatchNotifiesAssignee() throws Exception {
        evidence("========== 用例 3：AI 草稿人工派发 ==========");
        todoService.createAiTodos(1L, 1L,
                List.of(aiDraft("整理客户答谢会物料清单", 2L, new BigDecimal("0.90"))), 1L);
        TodoItem draft = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getSource, "AI").orderByDesc(TodoItem::getId).last("limit 1")).get(0);
        assertEquals(0, notifyCount(2L, "TODO_ASSIGNED", draft.getId()));

        String dispatchBody = "{\"assigneeId\":2,\"dueTime\":\"2026-12-05 18:00:00\"}";
        MvcResult dispatched = call("人工确认派发 AI 草稿",
                "POST /api/todo/" + draft.getId() + "/dispatch?operatorId=1", dispatchBody,
                post("/api/todo/" + draft.getId() + "/dispatch").param("operatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON).content(dispatchBody));
        assertEquals(200, dispatched.getResponse().getStatus());
        TodoItem after = todoMapper.selectById(draft.getId());
        assertEquals("DISPATCHED", after.getDispatchStatus());
        assertEquals(0, after.getNeedReview());
        assertEquals(1, notifyCount(2L, "TODO_ASSIGNED", draft.getId()));
        dbEvidence("AI 待办派发后", after);

        MvcResult dup = call("重复派发被拒", "POST /api/todo/" + draft.getId() + "/dispatch?operatorId=1",
                dispatchBody,
                post("/api/todo/" + draft.getId() + "/dispatch").param("operatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON).content(dispatchBody));
        assertEquals(409, dup.getResponse().getStatus());
        evidence("用例 3 通过：人工闸门之后才产生通知");
    }

    // ------------------------------------------------------------------
    // 用例 4：通知幂等
    // ------------------------------------------------------------------

    @Test
    @DisplayName("通知幂等：同用户+类型+业务对象只落一条，唯一索引兜底")
    void notifySendIsIdempotent() throws Exception {
        evidence("========== 用例 4：通知幂等 ==========");
        notifyService.send(2L, "TODO_ASSIGNED", "新待办：幂等验证", "截止时间：待定", "TODO", 999001L);
        notifyService.send(2L, "TODO_ASSIGNED", "新待办：幂等验证", "截止时间：待定", "TODO", 999001L);
        assertEquals(1, notifyCount(2L, "TODO_ASSIGNED", 999001L));
        notifyService.send(2L, "TODO_ASSIGNED", "新待办：另一对象", "截止时间：待定", "TODO", 999002L);
        assertEquals(1, notifyCount(2L, "TODO_ASSIGNED", 999002L));

        List<Map<String, Object>> indexes = jdbcTemplate.queryForList(
                "SHOW INDEX FROM notify_message WHERE Key_name = 'uk_user_type_biz'");
        assertFalse(indexes.isEmpty());
        evidence("唯一索引 uk_user_type_biz 存在，列：" + indexes.stream()
                .map(row -> String.valueOf(row.get("Column_name"))).toList());
        evidence("用例 4 通过：重复发送只落一条");
    }

    // ------------------------------------------------------------------
    // 用例 5：拦截器守住写操作
    // ------------------------------------------------------------------

    @Test
    @DisplayName("登录拦截器：匿名写 400、无效身份写 401、读操作放行")
    void loginInterceptorGuardsWrites() throws Exception {
        evidence("========== 用例 5：登录拦截器 ==========");
        String body = "{\"title\":\"匿名会议\",\"startTime\":\"2026-12-01 09:00:00\"}";
        MvcResult anonymous = call("匿名创建会议", "POST /api/meeting（无身份）", body,
                post("/api/meeting").contentType(MediaType.APPLICATION_JSON).content(body));
        assertEquals(400, anonymous.getResponse().getStatus());
        assertTrue(body(anonymous).contains("缺少操作人身份"));

        MvcResult invalid = call("无效身份创建会议", "POST /api/meeting?organizerId=999999", body,
                post("/api/meeting").param("organizerId", "999999")
                        .contentType(MediaType.APPLICATION_JSON).content(body));
        assertEquals(401, invalid.getResponse().getStatus());
        assertTrue(body(invalid).contains("操作人不存在"));

        MvcResult read = call("匿名读会议列表", "GET /api/meeting/page", null,
                get("/api/meeting/page"));
        assertEquals(200, read.getResponse().getStatus());
        assertTrue(body(read).contains("\"code\":0"));
        evidence("用例 5 通过：写操作必须有有效身份，读操作放行");
    }

    // ------------------------------------------------------------------
    // 用例 6：数据绑定与类型转换
    // ------------------------------------------------------------------

    @Test
    @DisplayName("数据绑定：Converter 枚举转换、@DateTimeFormat/@InitBinder 日期、@ModelAttribute 对象绑定")
    void dataBindingAndTypeConversion() throws Exception {
        evidence("========== 用例 6：数据绑定与类型转换 ==========");
        MvcResult byParam = call("枚举+日期参数绑定",
                "GET /api/statistics/meeting-status?status=published&startDate=2026-11-01&endDate=2026-12-31", null,
                get("/api/statistics/meeting-status")
                        .param("status", "published")
                        .param("startDate", "2026-11-01")
                        .param("endDate", "2026-12-31"));
        assertEquals(200, byParam.getResponse().getStatus());
        assertTrue(body(byParam).contains("\"code\":0"));

        MvcResult byForm = call("@ModelAttribute 对象绑定",
                "GET /api/statistics/meeting-status/form?status=PUBLISHED&startDate=2026-11-01", null,
                get("/api/statistics/meeting-status/form")
                        .param("status", "PUBLISHED").param("startDate", "2026-11-01"));
        assertEquals(200, byForm.getResponse().getStatus());

        MvcResult badEnum = call("非法枚举值", "GET /api/statistics/meeting-status?status=NOT_A_STATUS", null,
                get("/api/statistics/meeting-status").param("status", "NOT_A_STATUS"));
        assertEquals(400, badEnum.getResponse().getStatus());
        assertTrue(body(badEnum).contains("参数格式不正确"));

        MvcResult badDate = call("非法日期格式", "GET /api/statistics/meeting-status?startDate=2026/11/01", null,
                get("/api/statistics/meeting-status").param("startDate", "2026/11/01"));
        assertEquals(400, badDate.getResponse().getStatus());
        evidence("用例 6 通过：合法参数正确绑定，非法参数统一 400");
    }

    // ------------------------------------------------------------------
    // 用例 7：全局异常与页面跳转
    // ------------------------------------------------------------------

    @Test
    @DisplayName("全局异常：404/参数校验 400；PageController redirect 与 forward")
    void globalExceptionHandlingAndPageNavigation() throws Exception {
        evidence("========== 用例 7：全局异常与页面跳转 ==========");
        MvcResult notFound = call("不存在的会议", "GET /api/meeting/999999", null,
                get("/api/meeting/999999"));
        assertEquals(404, notFound.getResponse().getStatus());
        assertTrue(body(notFound).contains("会议不存在"));

        MvcResult invalid = call("标题为空触发 @Valid", "POST /api/meeting?organizerId=1",
                "{\"title\":\"\",\"startTime\":\"2026-12-01 09:00:00\"}",
                post("/api/meeting").param("organizerId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"startTime\":\"2026-12-01 09:00:00\"}"));
        assertEquals(400, invalid.getResponse().getStatus());
        assertTrue(body(invalid).contains("会议标题不能为空"));

        MvcResult home = call("首页 redirect", "GET /", null, get("/"));
        assertEquals(302, home.getResponse().getStatus());
        assertEquals("/index.html", home.getResponse().getRedirectedUrl());

        MvcResult entry = call("入口 forward", "GET /entry", null, get("/entry"));
        assertEquals("/index.html", entry.getResponse().getForwardedUrl());

        MvcResult legacy = call("旧链接 redirect", "GET /legacy/meeting/5", null,
                get("/legacy/meeting/5"));
        assertEquals(302, legacy.getResponse().getStatus());
        assertEquals("/app.html#meeting/5", legacy.getResponse().getRedirectedUrl());
        evidence("用例 7 通过：异常统一 Result 结构，redirect/forward 行为正确");
    }

    // ------------------------------------------------------------------
    // 用例 8：批量派发参数校验（List 元素校验失败统一 400）
    // ------------------------------------------------------------------

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("批量派发参数校验：元素缺负责人返回 400 而非 500，待办保持草稿")
    void batchDispatchValidationReturns400() throws Exception {
        evidence("========== 用例 8：批量派发参数校验 ==========");
        long todoId = todoService.create(simpleTodo("集成测试·批量校验"), 1L);
        try {
            String batchBody = "[{\"id\":" + todoId + "}]";
            MvcResult batch = call("批量派发（元素缺负责人）",
                    "POST /api/todo/dispatch-batch?operatorId=1", batchBody,
                    post("/api/todo/dispatch-batch").param("operatorId", "1")
                            .contentType(MediaType.APPLICATION_JSON).content(batchBody));
            assertEquals(400, batch.getResponse().getStatus());
            assertTrue(body(batch).contains("必须指定负责人"));
            assertEquals("DRAFT", todoMapper.selectById(todoId).getDispatchStatus());
            evidence("用例 8 通过：HandlerMethodValidationException 统一转 400 Result");
        } finally {
            cleanupTodos(List.of(todoId));
        }
    }

    // ------------------------------------------------------------------
    // 用例 9：批量派发原子性（需要观察真实回滚，挂起测试事务）
    // ------------------------------------------------------------------

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("批量派发原子性：第二条已派发触发 409，整批回滚，第一条仍是 DRAFT")
    void batchDispatchRollsBackAsAWhole() throws Exception {
        evidence("========== 用例 9：批量派发原子性 ==========");
        long first = todoService.create(simpleTodo("集成测试·批量派发 A"), 1L);
        long dispatched = todoService.create(simpleTodo("集成测试·批量派发 B"), 1L);
        try {
            // 先把第二条单独派发成功（独立事务已提交）
            String singleBody = "{\"assigneeId\":2,\"dueTime\":\"2026-12-05 18:00:00\"}";
            MvcResult single = call("预派发第二条",
                    "POST /api/todo/" + dispatched + "/dispatch?operatorId=1", singleBody,
                    post("/api/todo/" + dispatched + "/dispatch").param("operatorId", "1")
                            .contentType(MediaType.APPLICATION_JSON).content(singleBody));
            assertEquals(200, single.getResponse().getStatus());

            // 批量派发 [第一条, 已派发的第二条]：第二条在服务层抛 409，整批回滚
            String batchBody = "[{\"id\":" + first + ",\"assigneeId\":2},"
                    + "{\"id\":" + dispatched + ",\"assigneeId\":2}]";
            MvcResult batch = call("批量派发（第二条已派发）",
                    "POST /api/todo/dispatch-batch?operatorId=1", batchBody,
                    post("/api/todo/dispatch-batch").param("operatorId", "1")
                            .contentType(MediaType.APPLICATION_JSON).content(batchBody));
            assertEquals(409, batch.getResponse().getStatus());
            assertTrue(body(batch).contains("不能重复派发"));

            // 服务层事务是最外层，异常触发真实回滚：第一条的派发被撤销
            TodoItem afterFirst = todoMapper.selectById(first);
            assertEquals("DRAFT", afterFirst.getDispatchStatus());
            assertEquals(0, notifyCount(2L, "TODO_ASSIGNED", first));
            assertEquals(0, auditCount("TODO", "DISPATCH", first));
            dbEvidence("批量失败后第一条仍为草稿", afterFirst);
            evidence("用例 9 通过：任一条失败整批回滚，不会派了一半");
        } finally {
            // 清理本用例自行提交的数据，保持演示库干净
            cleanupTodos(List.of(first, dispatched));
            notifyMapper.delete(Wrappers.<NotifyMessage>lambdaQuery()
                    .eq(NotifyMessage::getType, "TODO_ASSIGNED")
                    .eq(NotifyMessage::getBizId, dispatched));
        }
    }

    /** 删除集成测试自行提交的待办及其 CREATE/DISPATCH 审计 */
    private void cleanupTodos(List<Long> ids) {
        ids.forEach(todoMapper::deleteById);
        operationLogMapper.delete(Wrappers.<OperationLog>lambdaQuery()
                .eq(OperationLog::getModule, "TODO")
                .in(OperationLog::getAction, List.of("CREATE", "DISPATCH"))
                .in(OperationLog::getBizId, ids));
    }

    // ------------------------------------------------------------------
    // 工具方法
    // ------------------------------------------------------------------

    private TodoDraft aiDraft(String content, Long assigneeId, BigDecimal confidence) {
        TodoDraft draft = new TodoDraft();
        draft.setContent(content);
        draft.setAssigneeId(assigneeId);
        draft.setDueTime(LocalDateTime.of(2026, 12, 5, 18, 0));
        draft.setPriority("NORMAL");
        draft.setConfidence(confidence);
        draft.setQuote("会议原文：请相关负责人在本周五前完成。");
        draft.setNeedReview(true);
        return draft;
    }

    private com.zhanshuihua.meeting.todo.dto.TodoForm simpleTodo(String content) {
        com.zhanshuihua.meeting.todo.dto.TodoForm form = new com.zhanshuihua.meeting.todo.dto.TodoForm();
        form.setContent(content);
        form.setPriority("NORMAL");
        return form;
    }

    private long notifyCount(Long userId, String type, Long bizId) {
        return notifyMapper.selectCount(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, userId)
                .eq(NotifyMessage::getType, type)
                .eq(NotifyMessage::getBizId, bizId));
    }

    private long auditCount(String module, String action, Long bizId) {
        return operationLogMapper.selectCount(Wrappers.<OperationLog>lambdaQuery()
                .eq(OperationLog::getModule, module)
                .eq(OperationLog::getAction, action)
                .eq(OperationLog::getBizId, bizId));
    }

    private long dataId(MvcResult result) throws IOException {
        return objectMapper.readTree(body(result)).path("data").asLong();
    }

    private String body(MvcResult result) throws IOException {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult call(String step, String requestLine, String requestBody,
                           MockHttpServletRequestBuilder builder) throws Exception {
        MvcResult result = mockMvc.perform(builder).andReturn();
        evidence("### " + step);
        evidence(requestLine);
        if (requestBody != null) {
            evidence("请求体: " + requestBody);
        }
        evidence("HTTP " + result.getResponse().getStatus()
                + " | X-Trace-Id=" + result.getResponse().getHeader("X-Trace-Id"));
        evidence("响应体: " + body(result));
        evidence("");
        return result;
    }

    private void dbEvidence(String label, Object row) {
        try {
            evidence("DB " + label + ": " + objectMapper.writeValueAsString(row));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void evidence(String text) {
        try {
            Files.writeString(EVIDENCE_FILE, text + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}