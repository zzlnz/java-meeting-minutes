package com.zhanshuihua.meeting.ai.pipeline;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 纪要质量复核：模型产出后回头查一遍，只标记不阻断。
 *
 * 提示词要求过、但流水线里一直没人验证的两条：
 * 1. todos[].quote 必须逐字摘自原文 —— AssigneeResolver 只验了负责人名字在不在 quote 里，
 *    没验 quote 本身能不能在转写里定位。
 * 2. summary 不要复述会议标题 —— 没人验。
 *
 * 故意做成纯规则、不调模型：复核是兜底检查，不该再引入一次超时风险和 token 成本。
 * 复核结论只降置信度和标记待复核，不改内容、不阻断落库（AI 只产草稿）。
 */
@Slf4j
@Component
public class MinutesReviewer {

    /** 查不到原文依据的待办，置信度封顶到 0.5 */
    private static final BigDecimal UNVERIFIED_CONFIDENCE_CAP = new BigDecimal("0.50");

    /** 定位 quote 时逐级缩短的最短长度，短于此不再尝试前缀匹配 */
    private static final int MIN_QUOTE_PREFIX = 6;

    public record Issue(String type, String detail) {
    }

    public record ReviewResult(List<Issue> issues, int unverifiableQuotes) {

        public boolean clean() {
            return issues.isEmpty();
        }
    }

    /**
     * @param transcript 原始转写全文；为空时不做 quote 校验，避免误报
     * @param meetingTitle 会议标题，用于判断摘要是否只是复述标题
     */
    public ReviewResult review(NormalizedMinutes minutes, String transcript, String meetingTitle) {
        List<Issue> issues = new ArrayList<>();
        int unverifiable = 0;

        for (TodoDraft todo : safe(minutes.getTodos())) {
            String quote = todo.getQuote();
            if (quote == null || quote.isBlank() || !locatable(quote, transcript)) {
                if (quote == null || quote.isBlank()) {
                    continue;
                }
                unverifiable++;
                todo.setNeedReview(true);
                todo.setConfidence(cap(todo.getConfidence()));
                issues.add(new Issue("QUOTE_NOT_FOUND",
                        "待办「" + brief(todo.getContent()) + "」的原文依据在转写里找不到"));
            }
        }

        for (AiMinutesJson.Decision decision : safe(minutes.getDecisions())) {
            String quote = decision.getQuote();
            if (quote != null && !quote.isBlank() && !locatable(quote, transcript)) {
                issues.add(new Issue("DECISION_QUOTE_NOT_FOUND",
                        "决策「" + brief(decision.getContent()) + "」的原文依据在转写里找不到"));
            }
        }

        String summary = minutes.getSummary();
        if (summary != null && meetingTitle != null) {
            String bareSummary = stripNoise(summary);
            String bareTitle = stripNoise(meetingTitle);
            if (!bareTitle.isEmpty() && bareSummary.equals(bareTitle)) {
                issues.add(new Issue("SUMMARY_RESTATES_TITLE", "摘要只是复述了会议标题，没有实质内容"));
            }
        }

        if (!issues.isEmpty()) {
            log.info("质量复核发现 {} 处问题，其中 {} 条待办依据无法定位", issues.size(), unverifiable);
        }
        return new ReviewResult(issues, unverifiable);
    }

    /**
     * 从最长前缀逐级缩短再定位，避免因为转写里一个标点差异就判成找不到。
     * 手法与 AssigneeResolver.resolveByContext 一致。
     */
    private boolean locatable(String quote, String transcript) {
        if (transcript == null || transcript.isBlank()) {
            return true;
        }
        String trimmed = quote.trim();
        for (int len = Math.min(12, trimmed.length()); len >= MIN_QUOTE_PREFIX; len--) {
            if (transcript.contains(trimmed.substring(0, len))) {
                return true;
            }
        }
        return trimmed.length() < MIN_QUOTE_PREFIX && transcript.contains(trimmed);
    }

    private BigDecimal cap(BigDecimal confidence) {
        if (confidence == null || confidence.compareTo(UNVERIFIED_CONFIDENCE_CAP) > 0) {
            return UNVERIFIED_CONFIDENCE_CAP;
        }
        return confidence;
    }

    private String stripNoise(String text) {
        return text.replaceAll("[\\s\\p{Punct}，。、；：？！“”‘’（）《》【】]", "");
    }

    private String brief(String content) {
        if (content == null) {
            return "";
        }
        String trimmed = content.trim();
        return trimmed.length() <= 20 ? trimmed : trimmed.substring(0, 20) + "…";
    }

    private <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
