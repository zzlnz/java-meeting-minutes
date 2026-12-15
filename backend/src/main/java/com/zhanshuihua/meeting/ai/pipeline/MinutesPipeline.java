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
 * 纪要抽取流水线：切块 -> 逐块抽取 -> 归并 -> 规则归一化。
 * 模型只产出草稿，落库由 MinutesService / TodoService 负责。
 *
 * 设计要点：
 * 1. 长会议先按字符数切块（带重叠），避免超出模型上下文；
 * 2. 每块独立调用大模型，再用一次归并调用合并；归并失败自动降级为本地规则合并；
 * 3. 模型输出的负责人、截止时间、置信度都要经过规则层二次校正，AI 不直接写业务表。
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
    // 忽略模型多返回的未知字段，避免提示词调整后反序列化直接报错
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** 按配置的块大小与重叠长度切分转写文本 */
    public List<String> segment(String transcript) {
        return chunker.split(transcript, props.getLlm().getChunkSize(), props.getLlm().getChunkOverlap());
    }

    /**
     * 抽取单个文本块：把会议元信息、参会人白名单、块序号和正文组装成提示词，
     * 调用大模型并解析为结构化 JSON。
     *
     * @param index 当前块序号（从 0 开始）
     * @param total 总块数，用于提示词告知模型进度
     * @param names 参会人白名单，约束模型只能从名单中填负责人
     */
    public AiMinutesJson extract(Long taskId, Meeting meeting, String chunk,
                                 int index, int total, List<String> names) {
        String userPrompt = PromptTemplates.extractUser(
                meeting.getTitle(), meeting.getStartTime(), names, index, total, chunk,
                meeting.getTemplateType());
        long start = System.currentTimeMillis();
        try {
            LlmClient.LlmResponse response = llmClient.chat(PromptTemplates.extractSystem(), userPrompt);
            // 完整记录请求/响应，便于 AI 任务追踪与答辩演示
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

    /**
     * 归并同一份会议的多个文本块结果。
     * 只有一块时无需调用模型；多块时让模型做跨块去重与摘要压缩，
     * 模型调用失败则降级为本地拼接 + 规则去重，保证任务不整体失败。
     */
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
            // 带上文件名/分类，让模型知道每条结论来自哪个附件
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
            // 本地合并不会产出冲突，需要单独把各文件的冲突项收集回来
            merged.setConflicts(collectConflicts(parts));
            traceService.artifact(taskId, "MERGE_FILES_FALLBACK", merged);
            return merged;
        }
    }

    /**
     * 规则归一化：把模型原始输出转成可落库的待办草稿。
     * 负责摘要兜底、议题/决策去重、负责人解析、截止时间换算、置信度计算。
     * 所有草稿 needReview=true，必须人工确认后才会进入待办表。
     */
    public NormalizedMinutes normalize(AiMinutesJson merged, Meeting meeting,
                                       List<UserRef> whitelist, String transcript) {
        NormalizedMinutes out = new NormalizedMinutes();

        // 摘要超长截断；模型没给摘要时，用前 4 个议题标题拼一个兜底摘要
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
            // 空内容直接丢弃，避免模型凑数产生空待办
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

            // 负责人解析：优先用模型给的姓名，匹配不上时回退到原文 quote 中找人名
            AssigneeResolver.Resolved assignee = assigneeResolver.resolve(
                    candidate.getAssignee(), candidate.getQuote(), whitelist, transcript);
            draft.setAssigneeId(assignee.userId());
            draft.setAssigneeName(assignee.name());

            // 自然语言时间（"下周五之前"）换算为具体截止时间，基准是会议开始时间
            draft.setDueTime(dateResolver.resolve(candidate.getDueText(), meeting.getStartTime()));

            // 置信度评分：基础 0.9，负责人需复核、无截止时间、无原文依据分别扣分，
            // 最终限制在 0.30~0.95，前端据此高亮需要人工核对的字段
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
        // 待办去重需要参会人名单做姓名归一（如"刘洋"/"Liu Yang"视为同一人）
        List<String> knownNames = whitelist == null ? List.of()
                : whitelist.stream().map(UserRef::name).filter(Objects::nonNull).toList();
        out.setTodos(todoDeduper.dedupe(todos, knownNames));
        return out;
    }

    /** 本地合并兜底：拼接各块文本，再走规则去重（不调用大模型） */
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

    /** 收集各块的观点冲突并按内容去重 */
    private List<AiMinutesJson.Conflict> collectConflicts(List<AiMinutesJson> parts) {
        List<AiMinutesJson.Conflict> conflicts = new ArrayList<>();
        for (AiMinutesJson part : parts) {
            if (part.getConflicts() != null) {
                conflicts.addAll(part.getConflicts());
            }
        }
        return dedupeConflicts(conflicts);
    }

    /** 冲突去重：议题 + 两种对立说法拼成唯一键，保持首次出现顺序 */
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

    /** 议题去重：标题完全相同或文本近似视为同一议题；合并来源文件，保留更长的结论 */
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
                // 同一议题来自多个文件：合并来源，并保留信息更完整的结论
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

    /** 标题精确相等或编辑距离近似（TextSimilarity）时判定为同一议题 */
    private AiMinutesJson.Topic findNearTopic(List<AiMinutesJson.Topic> topics, String title) {
        for (AiMinutesJson.Topic existing : topics) {
            String existingTitle = existing.getTitle();
            if (existingTitle.equals(title) || TextSimilarity.isNearDuplicate(existingTitle, title)) {
                return existing;
            }
        }
        return null;
    }

    /** 决策去重：先归一化措辞，再用轻量语义规则判断是否为同一决定；合并来源与原文依据 */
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
            // 已有决策缺少原文引用时，用新块的引用补上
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
        // 尾部只要存在任意一个连续两字片段相同，即认为措辞相近
        for (int i = 0; i + 1 < tailA.length(); i++) {
            if (tailB.contains(tailA.substring(i, i + 2))) {
                return true;
            }
        }
        return false;
    }

    /** 合并两个来源文件列表，去重并保持顺序 */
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

    /** 单列表去重（过滤空白） */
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

    /** 优先级归一化：非法值统一按 NORMAL 处理 */
    private String normalizePriority(String priority) {
        if (priority == null) {
            return "NORMAL";
        }
        String normalizedPriority = priority.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(normalizedPriority) ? normalizedPriority : "NORMAL";
    }

    /** 模型输出兜底：缺失的集合字段初始化为空列表，避免后续遍历 NPE；来源文件去重 */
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
