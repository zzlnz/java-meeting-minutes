package com.zhanshuihua.meeting.ai.pipeline;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.service.AiTraceService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.TextSimilarity;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private final TodoDeduper todoDeduper;
    private final AiTraceService traceService;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public List<String> segment(String transcript) {
        return chunker.split(transcript, props.getLlm().getChunkSize(), props.getLlm().getChunkOverlap());
    }

    public AiMinutesJson extract(Long taskId, Meeting meeting, String chunk,
                                 int index, int total, List<String> names) {
        String userPrompt = PromptTemplates.extractUser(
                meeting.getTitle(), meeting.getStartTime(), names, index, total, chunk,
                meeting.getTemplateType());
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

    /**
     * 跨文件归并：把每个文件的抽取结果合成一份统一纪要。
     * 失败时退化为本地合并，保证任务不会因为归并调用失败而整体失败。
     */
    public AiMinutesJson mergeFiles(Long taskId, Meeting meeting, List<FileExtract> files) {
        if (files.isEmpty()) {
            return new AiMinutesJson();
        }
        if (files.size() == 1) {
            AiMinutesJson only = files.get(0).getResult();
            sanitize(only);
            return only;
        }
        try {
            List<Map<String, Object>> payload = new ArrayList<>();
            for (FileExtract file : files) {
                payload.add(Map.of(
                        "fileId", file.getFileId(),
                        "fileName", file.getFileName(),
                        "category", file.getCategory(),
                        "result", file.getResult()));
            }
            String partsJson = mapper.writeValueAsString(payload);
            String userPrompt = PromptTemplates.mergeFilesUser(meeting.getTitle(), partsJson);
            LlmClient.LlmResponse response = llmClient.chat(PromptTemplates.mergeFilesSystem(), userPrompt);
            traceService.call(taskId, "MERGE_FILES", userPrompt, response);
            AiMinutesJson merged = mapper.readValue(response.getContent(), AiMinutesJson.class);
            sanitize(merged);
            traceService.artifact(taskId, "MERGE_FILES", merged);
            return merged;
        } catch (Exception e) {
            log.warn("跨文件归并调用失败，退化为本地合并：{}", e.getMessage());
            List<AiMinutesJson> parts = files.stream().map(FileExtract::getResult).toList();
            AiMinutesJson merged = mergeLocal(parts);
            merged.setConflicts(collectConflicts(parts));
            traceService.artifact(taskId, "MERGE_FILES_FALLBACK", merged);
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
        out.setConflicts(merged.getConflicts() == null ? new ArrayList<>() : merged.getConflicts());

        List<TodoDraft> todos = new ArrayList<>();
        for (AiMinutesJson.TodoCandidate candidate : merged.getTodos()) {
            if (candidate == null || candidate.getContent() == null || candidate.getContent().isBlank()) {
                continue;
            }
            String content = candidate.getContent().trim();

            TodoDraft draft = new TodoDraft();
            draft.setContent(content);
            draft.setQuote(candidate.getQuote());
            draft.setSourceFile(candidate.getSourceFile());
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
        List<String> knownNames = whitelist == null ? List.of()
                : whitelist.stream().map(UserRef::name).filter(Objects::nonNull).toList();
        out.setTodos(todoDeduper.dedupe(todos, knownNames));
        return out;
    }

    private AiMinutesJson mergeLocal(List<AiMinutesJson> parts) {
        AiMinutesJson merged = new AiMinutesJson();
        StringBuilder summary = new StringBuilder();
        List<AiMinutesJson.Topic> topics = new ArrayList<>();
        List<AiMinutesJson.Decision> decisions = new ArrayList<>();
        List<AiMinutesJson.TodoCandidate> todos = new ArrayList<>();
        List<AiMinutesJson.Conflict> conflicts = new ArrayList<>();
        for (AiMinutesJson part : parts) {
            if (part.getSummary() != null && !part.getSummary().isBlank()) {
                summary.append(part.getSummary()).append(" ");
            }
            topics.addAll(part.getTopics());
            decisions.addAll(part.getDecisions());
            todos.addAll(part.getTodos());
            if (part.getConflicts() != null) {
                conflicts.addAll(part.getConflicts());
            }
        }
        String summaryText = summary.toString().trim();
        merged.setSummary(summaryText.length() > MAX_SUMMARY_LENGTH ? summaryText.substring(0, MAX_SUMMARY_LENGTH) : summaryText);
        merged.setTopics(dedupeTopics(topics));
        merged.setDecisions(dedupeDecisions(decisions));
        merged.setTodos(todos);
        merged.setConflicts(dedupeConflicts(conflicts));
        return merged;
    }

    private List<AiMinutesJson.Conflict> collectConflicts(List<AiMinutesJson> parts) {
        List<AiMinutesJson.Conflict> conflicts = new ArrayList<>();
        for (AiMinutesJson part : parts) {
            if (part.getConflicts() != null) {
                conflicts.addAll(part.getConflicts());
            }
        }
        return dedupeConflicts(conflicts);
    }

    private List<AiMinutesJson.Conflict> dedupeConflicts(List<AiMinutesJson.Conflict> conflicts) {
        Set<String> keys = new LinkedHashSet<>();
        List<AiMinutesJson.Conflict> result = new ArrayList<>();
        for (AiMinutesJson.Conflict conflict : conflicts) {
            if (conflict == null) {
                continue;
            }
            String key = String.valueOf(conflict.getTopic()) + "|"
                    + String.valueOf(conflict.getStatementA()) + "|"
                    + String.valueOf(conflict.getStatementB());
            if (keys.add(key)) {
                result.add(conflict);
            }
        }
        return result;
    }

    private List<AiMinutesJson.Topic> dedupeTopics(List<AiMinutesJson.Topic> topics) {
        List<AiMinutesJson.Topic> result = new ArrayList<>();
        for (AiMinutesJson.Topic topic : topics) {
            if (topic == null || topic.getTitle() == null) {
                continue;
            }
            String key = topic.getTitle().trim();
            if (key.isEmpty()) {
                continue;
            }
            AiMinutesJson.Topic existing = findNearTopic(result, key);
            if (existing == null) {
                topic.setTitle(key);
                topic.setSourceFiles(mergeSourceList(topic.getSourceFiles()));
                result.add(topic);
            } else {
                existing.setSourceFiles(mergeSourceList(existing.getSourceFiles(), topic.getSourceFiles()));
                if (hasText(topic.getConclusion())) {
                    String candidateConclusion = topic.getConclusion().trim();
                    if (!hasText(existing.getConclusion())
                            || candidateConclusion.length() > existing.getConclusion().trim().length()) {
                        existing.setConclusion(candidateConclusion);
                    }
                }
            }
        }
        return result;
    }

    private AiMinutesJson.Topic findNearTopic(List<AiMinutesJson.Topic> topics, String title) {
        for (AiMinutesJson.Topic existing : topics) {
            String existingTitle = existing.getTitle();
            if (existingTitle.equals(title) || TextSimilarity.isNearDuplicate(existingTitle, title)) {
                return existing;
            }
        }
        return null;
    }

    private List<AiMinutesJson.Decision> dedupeDecisions(List<AiMinutesJson.Decision> decisions) {
        List<AiMinutesJson.Decision> result = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (AiMinutesJson.Decision decision : decisions) {
            if (decision == null || decision.getContent() == null) {
                continue;
            }
            String key = normalizeDecisionText(decision.getContent());
            if (key.isEmpty()) {
                continue;
            }
            int match = -1;
            for (int i = 0; i < keys.size(); i++) {
                if (semanticallySame(keys.get(i), key)) {
                    match = i;
                    break;
                }
            }
            if (match < 0) {
                decision.setSourceFiles(mergeSourceList(decision.getSourceFiles()));
                result.add(decision);
                keys.add(key);
                continue;
            }
            AiMinutesJson.Decision existing = result.get(match);
            existing.setSourceFiles(mergeSourceList(existing.getSourceFiles(), decision.getSourceFiles()));
            if (!hasText(existing.getQuote()) && hasText(decision.getQuote())) {
                existing.setQuote(decision.getQuote());
            }
        }
        return result;
    }

    /** 去掉标点和“会议决定/最终决定”等前缀，便于比较同一决定的不同说法 */
    private String normalizeDecisionText(String content) {
        String value = content == null ? "" : content.replaceAll("[\\p{Punct}，。；：、\\s]", "");
        String[] prefixes = {"会议决定", "会上决定", "最终决定", "经讨论决定", "讨论后决定", "决定", "明确", "确认"};
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String prefix : prefixes) {
                if (value.startsWith(prefix) && value.length() > prefix.length()) {
                    value = value.substring(prefix.length());
                    changed = true;
                }
            }
        }
        return value;
    }

    /**
     * 轻量语义去重：同一前缀（≥6 字）且尾部还有共同二元词，视为同一决定。
     * 例如“统一使用 JWT 做登录鉴权”和“统一使用 JWT 作为鉴权方案”会合并；
     * 而“统一使用 JWT”和“统一使用 OAuth”不会。
     */
    private boolean semanticallySame(String first, String second) {
        if (first.equals(second) || first.contains(second) || second.contains(first)) {
            return true;
        }
        int prefix = 0;
        int max = Math.min(first.length(), second.length());
        while (prefix < max && first.charAt(prefix) == second.charAt(prefix)) {
            prefix++;
        }
        if (prefix < 6) {
            return false;
        }
        String tailA = first.substring(prefix);
        String tailB = second.substring(prefix);
        if (tailA.isEmpty() || tailB.isEmpty()) {
            return true;
        }
        for (int i = 0; i + 1 < tailA.length(); i++) {
            if (tailB.contains(tailA.substring(i, i + 2))) {
                return true;
            }
        }
        return false;
    }

    private List<String> mergeSourceList(List<String> first, List<String> second) {
        List<String> result = new ArrayList<>(mergeSourceList(first));
        if (second != null) {
            for (String source : second) {
                if (hasText(source) && !result.contains(source)) {
                    result.add(source);
                }
            }
        }
        return result;
    }

    private List<String> mergeSourceList(List<String> sources) {
        List<String> result = new ArrayList<>();
        if (sources != null) {
            for (String source : sources) {
                if (hasText(source) && !result.contains(source)) {
                    result.add(source);
                }
            }
        }
        return result;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalizePriority(String priority) {
        if (priority == null) {
            return "NORMAL";
        }
        String normalizedPriority = priority.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(normalizedPriority) ? normalizedPriority : "NORMAL";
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
        if (json.getConflicts() == null) {
            json.setConflicts(new ArrayList<>());
        }
        for (AiMinutesJson.Topic topic : json.getTopics()) {
            if (topic != null) {
                topic.setSourceFiles(mergeSourceList(topic.getSourceFiles()));
            }
        }
        for (AiMinutesJson.Decision decision : json.getDecisions()) {
            if (decision != null) {
                decision.setSourceFiles(mergeSourceList(decision.getSourceFiles()));
            }
        }
    }
}
