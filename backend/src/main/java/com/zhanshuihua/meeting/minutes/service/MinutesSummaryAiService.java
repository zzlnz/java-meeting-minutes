package com.zhanshuihua.meeting.minutes.service;

import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.DateResolver;
import com.zhanshuihua.meeting.ai.pipeline.PromptTemplates;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.TextSimilarity;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.dto.MinutesExtractResult;
import com.zhanshuihua.meeting.minutes.dto.MinutesExtractTodo;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 只根据用户手写的摘要生成议题、决策和待办建议，不落库。
 * 待办的负责人会解析成会议成员 ID，截止时间由代码换算，模型只负责抄原文。
 */
@Service
@RequiredArgsConstructor
public class MinutesSummaryAiService {

    private static final int MAX_SUMMARY_LENGTH = 2000;
    private static final int MAX_TOPICS = 30;
    private static final int MAX_DECISIONS = 50;
    private static final int MAX_TODOS = 30;
    private static final int MAX_TODO_CONTENT = 500;

    private final LlmClient llmClient;
    private final MeetingService meetingService;
    private final DateResolver dateResolver;
    private final SysUserMapper userMapper;

    public MinutesExtractResult extract(Long meetingId, String summary) {
        String text = trim(summary);
        if (text.isEmpty()) {
            throw new BizException("请先填写会议摘要，再让 AI 识别议题和待办");
        }
        if (text.length() > MAX_SUMMARY_LENGTH) {
            throw new BizException("会议摘要不能超过 " + MAX_SUMMARY_LENGTH + " 字");
        }

        AiMinutesJson raw = llmClient.chatJson(
                PromptTemplates.summaryExtractSystem(),
                PromptTemplates.summaryExtractUser(text),
                AiMinutesJson.class);

        if (raw == null) {
            throw new BizException("模型返回为空，请稍后重试或手动填写");
        }

        Meeting meeting = meetingService.getMeeting(meetingId);
        Map<String, Long> memberIds = memberIds(meeting);
        LocalDateTime baseTime = meeting.getStartTime() == null
                ? LocalDateTime.now() : meeting.getStartTime();

        MinutesExtractResult result = new MinutesExtractResult();
        result.setTopics(normalizeTopics(raw.getTopics()));
        result.setDecisions(normalizeDecisions(raw.getDecisions()));
        result.setTodos(normalizeTodos(raw.getTodos(), memberIds, baseTime));
        return result;
    }

    private Map<String, Long> memberIds(Meeting meeting) {
        Map<String, Long> ids = new LinkedHashMap<>();
        if (meeting.getOrganizerId() != null) {
            SysUser organizer = userMapper.selectById(meeting.getOrganizerId());
            if (organizer != null) {
                ids.put(organizer.getName(), organizer.getId());
            }
        }
        meetingService.participantUsers(meeting.getId())
                .forEach(user -> ids.putIfAbsent(user.getName(), user.getId()));
        return ids;
    }

    private List<AiMinutesJson.Topic> normalizeTopics(List<AiMinutesJson.Topic> raw) {
        List<AiMinutesJson.Topic> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        for (AiMinutesJson.Topic item : raw) {
            if (item == null || !hasText(item.getTitle())) {
                continue;
            }
            AiMinutesJson.Topic topic = new AiMinutesJson.Topic();
            topic.setTitle(item.getTitle().trim());
            topic.setConclusion(trim(item.getConclusion()));
            list.add(topic);
            if (list.size() >= MAX_TOPICS) {
                break;
            }
        }
        return list;
    }

    private List<AiMinutesJson.Decision> normalizeDecisions(List<AiMinutesJson.Decision> raw) {
        List<AiMinutesJson.Decision> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        for (AiMinutesJson.Decision item : raw) {
            if (item == null || !hasText(item.getContent())) {
                continue;
            }
            AiMinutesJson.Decision decision = new AiMinutesJson.Decision();
            decision.setContent(item.getContent().trim());
            decision.setQuote(trim(item.getQuote()));
            list.add(decision);
            if (list.size() >= MAX_DECISIONS) {
                break;
            }
        }
        return list;
    }

    private List<MinutesExtractTodo> normalizeTodos(List<AiMinutesJson.TodoCandidate> raw,
                                                    Map<String, Long> memberIds,
                                                    LocalDateTime baseTime) {
        List<MinutesExtractTodo> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        for (AiMinutesJson.TodoCandidate item : raw) {
            if (item == null || !hasText(item.getContent())) {
                continue;
            }
            String content = item.getContent().trim();
            if (content.length() > MAX_TODO_CONTENT) {
                content = content.substring(0, MAX_TODO_CONTENT);
            }
            String assignee = trim(item.getAssignee());
            MinutesExtractTodo todo = new MinutesExtractTodo();
            todo.setContent(content);
            todo.setAssigneeName(assignee.isEmpty() ? null : assignee);
            todo.setAssigneeId(assignee.isEmpty() ? null : memberIds.get(assignee));
            todo.setDueTime(dateResolver.resolve(item.getDueText(), baseTime));
            todo.setPriority(normalizePriority(item.getPriority()));
            todo.setQuote(trim(item.getQuote()));

            int dupIdx = indexOfNearDuplicate(list, todo, memberIds.keySet());
            if (dupIdx >= 0) {
                list.set(dupIdx, mergeTodo(list.get(dupIdx), todo));
                continue;
            }
            list.add(todo);
            if (list.size() >= MAX_TODOS) {
                break;
            }
        }
        return list;
    }

    private int indexOfNearDuplicate(List<MinutesExtractTodo> kept, MinutesExtractTodo candidate,
                                     Set<String> memberNames) {
        for (int i = 0; i < kept.size(); i++) {
            MinutesExtractTodo existing = kept.get(i);
            boolean bothAssignedDifferent = existing.getAssigneeId() != null
                    && candidate.getAssigneeId() != null
                    && !Objects.equals(existing.getAssigneeId(), candidate.getAssigneeId());
            boolean dup = bothAssignedDifferent
                    ? TextSimilarity.isNearDuplicate(existing.getContent(), candidate.getContent())
                    : TextSimilarity.isNearDuplicate(existing.getContent(), candidate.getContent(), memberNames);
            if (dup) {
                return i;
            }
        }
        return -1;
    }

    private MinutesExtractTodo mergeTodo(MinutesExtractTodo existing, MinutesExtractTodo incoming) {
        boolean incomingLonger = incoming.getContent().trim().length() > existing.getContent().trim().length();
        MinutesExtractTodo primary = incomingLonger ? incoming : existing;
        MinutesExtractTodo secondary = incomingLonger ? existing : incoming;

        if (primary.getAssigneeId() == null && secondary.getAssigneeId() != null) {
            primary.setAssigneeId(secondary.getAssigneeId());
            primary.setAssigneeName(secondary.getAssigneeName());
        } else if (!hasText(primary.getAssigneeName()) && hasText(secondary.getAssigneeName())) {
            primary.setAssigneeName(secondary.getAssigneeName());
        }
        if (primary.getDueTime() == null && secondary.getDueTime() != null) {
            primary.setDueTime(secondary.getDueTime());
        }
        if (!hasText(primary.getQuote()) && hasText(secondary.getQuote())) {
            primary.setQuote(secondary.getQuote());
        }
        if (priorityRank(secondary.getPriority()) > priorityRank(primary.getPriority())) {
            primary.setPriority(secondary.getPriority());
        }
        return primary;
    }

    private int priorityRank(String priority) {
        if ("HIGH".equalsIgnoreCase(priority)) {
            return 3;
        }
        if ("NORMAL".equalsIgnoreCase(priority)) {
            return 2;
        }
        if ("LOW".equalsIgnoreCase(priority)) {
            return 1;
        }
        return 0;
    }

    private String normalizePriority(String value) {
        if (!hasText(value)) {
            return "NORMAL";
        }
        String priority = value.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(priority) ? priority : "NORMAL";
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
