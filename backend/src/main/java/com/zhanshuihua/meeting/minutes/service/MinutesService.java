package com.zhanshuihua.meeting.minutes.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.zhanshuihua.meeting.ai.dto.BatchSourceFile;
import com.zhanshuihua.meeting.ai.dto.ChunkGap;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.dto.MinutesForm;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.todo.dto.TodoForm;
import com.zhanshuihua.meeting.todo.service.TodoService;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class MinutesService {

    private static final int MAX_SUMMARY_LENGTH = 2000;
    private static final int MAX_TOPICS = 30;
    private static final int MAX_DECISIONS = 50;
    private static final int MAX_TODOS = 30;
    private static final int MAX_TODO_CONTENT = 500;

    private final MeetingMinutesMapper minutesMapper;
    private final MeetingService meetingService;
    private final NotifyService notifyService;
    private final AuditService auditService;
    private final SysUserMapper userMapper;
    private final TodoService todoService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 手工写纪要：第一幕「纯业务」走的就是这条 */
    @Transactional(rollbackFor = Exception.class)
    public Long createManual(MinutesForm form, Long userId) {
        if (form.getMeetingId() == null) {
            throw new BizException("必须指定会议");
        }
        Meeting meeting = meetingService.getMeeting(form.getMeetingId());
        checkManagePermission(meeting, null, userId);
        validateAndNormalize(form);
        List<TodoForm> todos = parseManualTodos(form.getTodos(), meeting);

        MeetingMinutes minutes = newMeetingMinutes(form.getMeetingId(), userId);
        minutes.setSource("MANUAL");
        minutes.setSummary(form.getSummary());
        minutes.setTopics(form.getTopics());
        minutes.setDecisions(form.getDecisions());
        minutesMapper.insert(minutes);
        syncManualTodos(minutes.getId(), form.getMeetingId(), userId, todos);

        // 已经存在正式版本时，新版本草稿不把会议打回“纪要待确认”
        if (!hasPublished(form.getMeetingId())) {
            meetingService.markMinutesPending(form.getMeetingId());
        }
        auditService.record(userId, "MINUTES", "CREATE", minutes.getId(), "手工创建纪要");
        if (Boolean.TRUE.equals(form.getPublishNow())) {
            publish(minutes.getId(), userId);
        }
        return minutes.getId();
    }

    /** AI 流水线跑完后落草稿，不直接发布 */
    public Long saveAiDraft(Long meetingId, NormalizedMinutes normalized, Long taskId) {
        return saveAiDraft(meetingId, normalized, taskId, null, null, null, null);
    }

    /** 批量生成：额外保存来源文件、跨文件冲突、批次任务号和分块缺口 */
    public Long saveAiDraft(Long meetingId, NormalizedMinutes normalized, Long taskId,
                            List<BatchSourceFile> sourceFiles,
                            List<AiMinutesJson.Conflict> conflicts,
                            String batchTaskNo,
                            List<ChunkGap> gaps) {
        MeetingMinutes reusable = findReusableAiDraft(meetingId);
        MeetingMinutes minutes = reusable != null ? reusable : newMeetingMinutes(meetingId, 1L);
        minutes.setSource("AI");
        minutes.setSummary(normalized.getSummary());
        minutes.setBatchTaskNo(batchTaskNo);
        try {
            minutes.setTopics(objectMapper.writeValueAsString(normalized.getTopics()));
            minutes.setDecisions(objectMapper.writeValueAsString(normalized.getDecisions()));
            if (sourceFiles != null) {
                minutes.setSourceFiles(objectMapper.writeValueAsString(sourceFiles));
            }
            if (conflicts != null) {
                minutes.setConflicts(objectMapper.writeValueAsString(conflicts));
            }
            if (gaps != null && !gaps.isEmpty()) {
                minutes.setGaps(objectMapper.writeValueAsString(gaps));
            }
        } catch (Exception e) {
            throw new BizException("纪要序列化失败");
        }
        if (reusable != null) {
            minutesMapper.updateById(minutes);
        } else {
            minutesMapper.insert(minutes);
        }
        log.info("AI 纪要草稿已落库 minutesId={} meetingId={} taskId={} batch={} reused={}",
                minutes.getId(), meetingId, taskId, batchTaskNo, reusable != null);
        return minutes.getId();
    }

    /** 未发布的 AI 草稿只保留一份：重新生成覆盖它，而不是堆版本。已发布与人工纪要一律不碰。 */
    private MeetingMinutes findReusableAiDraft(Long meetingId) {
        List<MeetingMinutes> list = minutesMapper.selectList(Wrappers.<MeetingMinutes>lambdaQuery()
                .eq(MeetingMinutes::getMeetingId, meetingId)
                .orderByDesc(MeetingMinutes::getVersion));
        for (MeetingMinutes minutes : list) {
            if ("AI".equals(minutes.getSource()) && "DRAFT".equals(minutes.getConfirmStatus())) {
                return minutes;
            }
        }
        return null;
    }

    public MeetingMinutes latest(Long meetingId) {
        List<MeetingMinutes> list = minutesMapper.selectList(Wrappers.<MeetingMinutes>lambdaQuery()
                .eq(MeetingMinutes::getMeetingId, meetingId)
                .orderByDesc(MeetingMinutes::getVersion)
                .last("limit 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    public List<MeetingMinutes> versions(Long meetingId) {
        return minutesMapper.selectList(Wrappers.<MeetingMinutes>lambdaQuery()
                .eq(MeetingMinutes::getMeetingId, meetingId)
                .orderByDesc(MeetingMinutes::getVersion));
    }

    /**
     * AI 从摘要生成议题/决策前的权限校验：与编辑当前最新版本一致。
     */
    public void assertCanExtract(Long meetingId, Long userId) {
        if (meetingId == null) {
            throw new BizException("必须指定会议");
        }
        Meeting meeting = meetingService.getMeeting(meetingId);
        MeetingMinutes latest = latest(meetingId);
        checkManagePermission(meeting, latest == null ? null : latest.getCreatedBy(), userId);
    }

    public MeetingMinutes get(Long id) {
        MeetingMinutes minutes = minutesMapper.selectById(id);
        if (minutes == null) {
            throw new BizException(404, "纪要不存在");
        }
        return minutes;
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, MinutesForm form, Long userId) {
        MeetingMinutes minutes = get(id);
        Meeting meeting = meetingService.getMeeting(minutes.getMeetingId());
        checkManagePermission(meeting, minutes.getCreatedBy(), userId);
        if ("PUBLISHED".equals(minutes.getConfirmStatus())) {
            throw new BizException("已发布的纪要不能再改，请新建版本");
        }
        validateAndNormalize(form);
        List<TodoForm> todos = form.getTodos() == null ? null : parseManualTodos(form.getTodos(), meeting);
        minutes.setSummary(form.getSummary());
        minutes.setTopics(form.getTopics());
        minutes.setDecisions(form.getDecisions());
        minutesMapper.updateById(minutes);
        if (todos != null) {
            syncManualTodos(minutes.getId(), minutes.getMeetingId(), userId, todos);
        }
        auditService.record(userId, "MINUTES", "UPDATE", id, "编辑纪要");
        if (Boolean.TRUE.equals(form.getPublishNow())) {
            publish(id, userId);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(Long id, Long userId) {
        MeetingMinutes minutes = get(id);
        Meeting meeting = meetingService.getMeeting(minutes.getMeetingId());
        checkManagePermission(meeting, minutes.getCreatedBy(), userId);
        if ("PUBLISHED".equals(minutes.getConfirmStatus())) {
            throw new BizException("纪要已发布");
        }
        if ("CANCELLED".equals(meeting.getStatus())) {
            throw new BizException(409, "会议已取消，不能发布纪要");
        }
        if (!Set.of("FINISHED", "MINUTES_PENDING", "PUBLISHED").contains(meeting.getStatus())) {
            throw new BizException(409, "请先结束会议再发布纪要");
        }
        if (!StringUtils.hasText(minutes.getSummary())) {
            throw new BizException("纪要摘要为空，不能发布");
        }
        minutes.setConfirmStatus("PUBLISHED");
        minutes.setPublishedBy(userId);
        minutes.setPublishedAt(LocalDateTime.now());
        minutesMapper.updateById(minutes);

        meetingService.markPublished(minutes.getMeetingId());
        Set<Long> recipients = new LinkedHashSet<>();
        // 发起人也收一份发布回执，避免组织者看不到自己主持会议的结果
        if (meeting.getOrganizerId() != null) {
            recipients.add(meeting.getOrganizerId());
        }
        meetingService.participantUsers(minutes.getMeetingId()).forEach(user -> recipients.add(user.getId()));
        recipients.forEach(uid ->
                notifyService.send(uid, "MINUTES_PUBLISHED",
                        "纪要与待办已发布",
                        "会议纪要 #" + minutes.getId() + " 已发布，请查看待办",
                        "MINUTES", minutes.getId()));

        auditService.record(userId, "MINUTES", "PUBLISH", id, "发布纪要");
        log.info("纪要发布 id={} meetingId={}", id, minutes.getMeetingId());
    }

    private void syncManualTodos(Long minutesId, Long meetingId, Long userId, List<TodoForm> todos) {
        todoService.deleteManualDrafts(minutesId);
        for (TodoForm todo : todos) {
            todo.setMinutesId(minutesId);
            todo.setMeetingId(meetingId);
            todo.setSource("MANUAL");
            todo.setNeedReview(0);
            todoService.create(todo, userId);
        }
    }

    /**
     * 手动待办与 AI 待办使用同一张 todo_item 表：
     * 负责人、截止时间、优先级都由用户填写；保存后先落 DRAFT，确认派发后才发通知。
     */
    private List<TodoForm> parseManualTodos(String raw, Meeting meeting) {
        List<TodoForm> result = new ArrayList<>();
        if (!StringUtils.hasText(raw)) {
            return result;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (Exception e) {
            throw new BizException("待办格式不正确，必须是 JSON 数组");
        }
        if (!root.isArray()) {
            throw new BizException("待办格式不正确，必须是 JSON 数组");
        }
        Set<Long> assigneeIds = new LinkedHashSet<>();
        if (meeting.getOrganizerId() != null) {
            assigneeIds.add(meeting.getOrganizerId());
        }
        meetingService.participantUsers(meeting.getId()).forEach(user -> assigneeIds.add(user.getId()));

        for (JsonNode item : root) {
            if (!item.isObject()) {
                throw new BizException("待办中的每一行都必须是对象");
            }
            String content = item.path("content").asText("").trim();
            String dueText = item.path("dueTime").asText("").trim();
            Long assigneeId = null;
            JsonNode assigneeNode = item.get("assigneeId");
            if (assigneeNode != null && !assigneeNode.isNull()
                    && StringUtils.hasText(assigneeNode.asText())) {
                assigneeId = assigneeNode.asLong(0L);
                if (assigneeId <= 0) {
                    throw new BizException("待办负责人格式不正确");
                }
            }
            if (content.isEmpty() && assigneeId == null && dueText.isEmpty()) {
                continue;
            }
            if (content.isEmpty()) {
                throw new BizException("待办中有一行缺少内容");
            }
            if (content.length() > MAX_TODO_CONTENT) {
                throw new BizException("待办内容不能超过 " + MAX_TODO_CONTENT + " 字");
            }
            if (assigneeId != null && !assigneeIds.contains(assigneeId)) {
                throw new BizException("待办负责人必须是本场会议的参会人或组织者");
            }
            LocalDateTime dueTime = parseDueTime(dueText);
            TodoForm todo = new TodoForm();
            todo.setContent(content);
            todo.setAssigneeId(assigneeId);
            todo.setDueTime(dueTime);
            todo.setPriority(normalizePriority(item.path("priority").asText("")));
            result.add(todo);
            if (result.size() > MAX_TODOS) {
                throw new BizException("待办最多支持 " + MAX_TODOS + " 条");
            }
        }
        return result;
    }

    private LocalDateTime parseDueTime(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String value = text.trim();
        for (String pattern : List.of("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm",
                "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd'T'HH:mm:ss")) {
            try {
                return LocalDateTime.parse(value, DateTimeFormatter.ofPattern(pattern));
            } catch (DateTimeParseException ignored) {
                // try next pattern
            }
        }
        throw new BizException("待办截止时间格式不正确");
    }

    private String normalizePriority(String value) {
        if (!StringUtils.hasText(value)) {
            return "NORMAL";
        }
        String priority = value.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(priority) ? priority : "NORMAL";
    }

    private void checkManagePermission(Meeting meeting, Long createdBy, Long userId) {
        SysUser operator = userId == null ? null : userMapper.selectById(userId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(operator.getRole());
        boolean organizer = Objects.equals(meeting.getOrganizerId(), userId);
        boolean creator = createdBy != null && Objects.equals(createdBy, userId);
        if (!admin && !organizer && !creator) {
            throw new BizException(403, "只有会议组织者、纪要创建人或管理员可以编辑/发布纪要");
        }
    }

    private void validateAndNormalize(MinutesForm form) {
        String summary = trim(form.getSummary());
        if (!StringUtils.hasText(summary)) {
            throw new BizException("请填写会议摘要");
        }
        if (summary.length() > MAX_SUMMARY_LENGTH) {
            throw new BizException("会议摘要不能超过 " + MAX_SUMMARY_LENGTH + " 字");
        }
        form.setSummary(summary);
        form.setTopics(normalizeArray(form.getTopics(), "议题", "title", "conclusion", MAX_TOPICS));
        form.setDecisions(normalizeArray(form.getDecisions(), "决策点", "content", "quote", MAX_DECISIONS));
    }

    /**
     * 前端提交的是 JSON 数组；这里统一清洗成只含约定字段的结构，避免脏 JSON 落库。
     * 允许整行留空后忽略，但填了内容就必须有必填字段。
     */
    private String normalizeArray(String raw, String label, String requiredField,
                                  String optionalField, int maxSize) {
        if (!StringUtils.hasText(raw)) {
            return "[]";
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (Exception e) {
            throw new BizException(label + "格式不正确，必须是 JSON 数组");
        }
        if (!root.isArray()) {
            throw new BizException(label + "格式不正确，必须是 JSON 数组");
        }
        ArrayNode normalized = objectMapper.createArrayNode();
        for (JsonNode item : root) {
            if (!item.isObject()) {
                throw new BizException(label + "中的每一行都必须是对象");
            }
            String required = item.path(requiredField).asText("").trim();
            String optional = item.path(optionalField).asText("").trim();
            if (required.isEmpty() && optional.isEmpty()) {
                continue;
            }
            if (required.isEmpty()) {
                throw new BizException(label + "中有一行缺少必填内容");
            }
            ObjectNode row = objectMapper.createObjectNode();
            row.put(requiredField, required);
            row.put(optionalField, optional);
            // 批量生成的来源标签在人工编辑后仍保留
            if (item.has("sourceFiles") && item.get("sourceFiles").isArray()) {
                ArrayNode sources = objectMapper.createArrayNode();
                for (JsonNode source : item.get("sourceFiles")) {
                    String name = source.asText("").trim();
                    if (!name.isEmpty()) {
                        sources.add(name);
                    }
                }
                if (sources.size() > 0) {
                    row.set("sourceFiles", sources);
                }
            }
            normalized.add(row);
            if (normalized.size() > maxSize) {
                throw new BizException(label + "最多支持 " + maxSize + " 行");
            }
        }
        return normalized.toString();
    }

    private boolean hasPublished(Long meetingId) {
        return minutesMapper.selectCount(Wrappers.<MeetingMinutes>lambdaQuery()
                .eq(MeetingMinutes::getMeetingId, meetingId)
                .eq(MeetingMinutes::getConfirmStatus, "PUBLISHED")) > 0;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private MeetingMinutes newMeetingMinutes(Long meetingId, Long userId) {
        MeetingMinutes minutes = new MeetingMinutes();
        minutes.setMeetingId(meetingId);
        minutes.setVersion(nextVersion(meetingId));
        minutes.setConfirmStatus("DRAFT");
        minutes.setCreatedBy(userId);
        return minutes;
    }

    private int nextVersion(Long meetingId) {
        List<MeetingMinutes> list = minutesMapper.selectList(Wrappers.<MeetingMinutes>lambdaQuery()
                .eq(MeetingMinutes::getMeetingId, meetingId)
                .orderByDesc(MeetingMinutes::getVersion)
                .last("limit 1"));
        return list.isEmpty() ? 1 : list.get(0).getVersion() + 1;
    }

    /** 预留给前端渲染：把 JSON 字符串转回对象 */
    public AiMinutesJson parseForView(MeetingMinutes minutes) {
        AiMinutesJson json = new AiMinutesJson();
        json.setSummary(minutes.getSummary());
        return json;
    }
}
