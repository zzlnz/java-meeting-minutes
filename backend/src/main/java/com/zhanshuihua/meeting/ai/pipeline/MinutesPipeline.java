package com.zhanshuihua.meeting.ai.pipeline;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.service.AiTraceService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 五段流水线：切块 -> 逐块抽取 -> 归并 -> 规则归一化。
 * 模型只产出草稿，落库由 MinutesService / TodoService 负责。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MinutesPipeline {

    /** 与手动纪要保持一致，避免长会摘要被截成 300 字 */
    private static final int MAX_SUMMARY_LENGTH = 2000;

    private final LlmClient llmClient;
    private final AiProperties props;
    private final TextChunker chunker;
    private final AssigneeResolver assigneeResolver;
    private final DateResolver dateResolver;
    private final AiTraceService traceService;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public List<String> segment(String transcript) {
        return chunker.split(transcript, props.getLlm().getChunkSize(), props.getLlm().getChunkOverlap());
    }

    public AiMinutesJson extract(Long taskId, Meeting meeting, String chunk,
                                 int index, int total, List<String> names) {
        String userPrompt = PromptTemplates.extractUser(
                meeting.getTitle(), meeting.getStartTime(), names, index, total, chunk);
        long start = System.currentTimeMillis();
        try {
            LlmClient.LlmResponse response = llmClient.chat(PromptTemplates.extractSystem(), userPrompt);
            traceService.call(taskId, "EXTRACT#" + index, userPrompt, response);
            AiMinutesJson json = mapper.readValue(response.getContent(), AiMinutesJson.class);
            sanitize(json);
            traceService.artifact(taskId, "EXTRACT", json);
            return json;
        } catch (Exception e) {
            traceService.fail(taskId, "EXTRACT#" + index, userPrompt,
                    e.getMessage(), System.currentTimeMillis() - start);
            throw e instanceof BizException be ? be : new BizException("待办抽取失败：" + e.getMessage());
        }
    }

    public AiMinutesJson merge(Long taskId, Meeting meeting, List<AiMinutesJson> parts) {
        if (parts.isEmpty()) {
            return new AiMinutesJson();
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        try {
            String partsJson = mapper.writeValueAsString(parts);
            String userPrompt = PromptTemplates.mergeUser(meeting.getTitle(), partsJson);
            LlmClient.LlmResponse response = llmClient.chat(PromptTemplates.mergeSystem(), userPrompt);
            traceService.call(taskId, "MERGE", userPrompt, response);
            AiMinutesJson merged = mapper.readValue(response.getContent(), AiMinutesJson.class);
            sanitize(merged);
            traceService.artifact(taskId, "MERGE", merged);
            return merged;
        } catch (Exception e) {
            // 归并失败不至于让整个任务失败，退化为本地合并
            log.warn("归并调用失败，退化为本地合并：{}", e.getMessage());
            AiMinutesJson merged = mergeLocal(parts);
            traceService.artifact(taskId, "MERGE_FALLBACK", merged);
            return merged;
        }
    }

    public NormalizedMinutes normalize(AiMinutesJson merged, Meeting meeting,
                                       List<UserRef> whitelist, String transcript) {
        NormalizedMinutes out = new NormalizedMinutes();

        String summary = merged.getSummary() == null ? "" : merged.getSummary().trim();
        if (summary.length() > MAX_SUMMARY_LENGTH) {
            summary = summary.substring(0, MAX_SUMMARY_LENGTH);
        }
        if (summary.isEmpty() && !merged.getTopics().isEmpty()) {
            summary = merged.getTopics().stream()
                    .map(AiMinutesJson.Topic::getTitle)
                    .filter(t -> t != null && !t.isBlank())
                    .limit(4)
                    .reduce((a, b) -> a + "；" + b)
                    .orElse("会议已完成，详见议题与决策记录。");
        }
        out.setSummary(summary);

        out.setTopics(dedupeTopics(merged.getTopics()));
        out.setDecisions(dedupeDecisions(merged.getDecisions()));

        List<TodoDraft> todos = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AiMinutesJson.TodoCandidate candidate : merged.getTodos()) {
            if (candidate == null || candidate.getContent() == null || candidate.getContent().isBlank()) {
                continue;
            }
            String content = candidate.getContent().trim();
            String key = content.replaceAll("[\\p{Punct}，。；：、\\s]", "");
            if (key.isEmpty() || !seen.add(key)) {
                continue;
            }

            TodoDraft draft = new TodoDraft();
            draft.setContent(content);
            draft.setQuote(candidate.getQuote());
            draft.setPriority(normalizePriority(candidate.getPriority()));
            draft.setNeedReview(true);   // AI 产出的一律先待人工确认

            AssigneeResolver.Resolved assignee = assigneeResolver.resolve(
                    candidate.getAssignee(), candidate.getQuote(), whitelist, transcript);
            draft.setAssigneeId(assignee.userId());
            draft.setAssigneeName(assignee.name());

            draft.setDueTime(dateResolver.resolve(candidate.getDueText(), meeting.getStartTime()));

            double confidence = 0.9;
            if (assignee.needReview()) {
                confidence -= 0.2;
            }
            if (draft.getDueTime() == null) {
                confidence -= 0.15;
            }
            if (candidate.getQuote() == null || candidate.getQuote().isBlank()) {
                confidence -= 0.1;
            }
            confidence = Math.max(0.3, Math.min(0.95, confidence));
            draft.setConfidence(BigDecimal.valueOf(Math.round(confidence * 100) / 100.0));

            log.info("待办归一化：{} -> 负责人 {}，截止 {}，需复核 {}",
                    content, assignee.name(), draft.getDueTime(), assignee.needReview());
            todos.add(draft);
        }
        out.setTodos(todos);
        return out;
    }

    private AiMinutesJson mergeLocal(List<AiMinutesJson> parts) {
        AiMinutesJson merged = new AiMinutesJson();
        StringBuilder summary = new StringBuilder();
        List<AiMinutesJson.Topic> topics = new ArrayList<>();
        List<AiMinutesJson.Decision> decisions = new ArrayList<>();
        List<AiMinutesJson.TodoCandidate> todos = new ArrayList<>();
        for (AiMinutesJson part : parts) {
            if (part.getSummary() != null && !part.getSummary().isBlank()) {
                summary.append(part.getSummary()).append(" ");
            }
            topics.addAll(part.getTopics());
            decisions.addAll(part.getDecisions());
            todos.addAll(part.getTodos());
        }
        String s = summary.toString().trim();
        merged.setSummary(s.length() > MAX_SUMMARY_LENGTH ? s.substring(0, MAX_SUMMARY_LENGTH) : s);
        merged.setTopics(dedupeTopics(topics));
        merged.setDecisions(dedupeDecisions(decisions));
        merged.setTodos(todos);
        return merged;
    }

    private List<AiMinutesJson.Topic> dedupeTopics(List<AiMinutesJson.Topic> topics) {
        Set<String> keys = new LinkedHashSet<>();
        List<AiMinutesJson.Topic> result = new ArrayList<>();
        for (AiMinutesJson.Topic topic : topics) {
            if (topic == null || topic.getTitle() == null) {
                continue;
            }
            String key = topic.getTitle().trim();
            if (key.isEmpty() || !keys.add(key)) {
                continue;
            }
            result.add(topic);
        }
        return result;
    }

    private List<AiMinutesJson.Decision> dedupeDecisions(List<AiMinutesJson.Decision> decisions) {
        Set<String> keys = new LinkedHashSet<>();
        List<AiMinutesJson.Decision> result = new ArrayList<>();
        for (AiMinutesJson.Decision decision : decisions) {
            if (decision == null || decision.getContent() == null) {
                continue;
            }
            String key = decision.getContent().replaceAll("[\\p{Punct}，。；：、\\s]", "");
            if (key.isEmpty() || !keys.add(key)) {
                continue;
            }
            result.add(decision);
        }
        return result;
    }

    private String normalizePriority(String priority) {
        if (priority == null) {
            return "NORMAL";
        }
        String p = priority.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(p) ? p : "NORMAL";
    }

    private void sanitize(AiMinutesJson json) {
        if (json.getTopics() == null) {
            json.setTopics(new ArrayList<>());
        }
        if (json.getDecisions() == null) {
            json.setDecisions(new ArrayList<>());
        }
        if (json.getTodos() == null) {
            json.setTodos(new ArrayList<>());
        }
    }
}
