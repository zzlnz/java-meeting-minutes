package com.zhanshuihua.meeting.ai.pipeline;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纪要质量复核：模型产出后回头查一遍，只标记不阻断。
 *
 * 兼容中文、粤语口语和英文多语种转写定位：
 * 1. 先做精确前缀包含匹配；
 * 2. 再做归一化（去空白、去标点、大小写折叠、简繁常见字归并）后的多锚点滑窗匹配；
 * 3. 对英文句子补充实词词重叠率 + 连续两词短语校验，避免因大小写或轻微语法调整误判。
 */
@Slf4j
@Component
public class MinutesReviewer {

    /** 查不到原文依据的待办，置信度封顶到 0.5 */
    private static final BigDecimal UNVERIFIED_CONFIDENCE_CAP = new BigDecimal("0.50");

    /** 定位 quote 时逐级缩短的最短长度，短于此不再尝试前缀匹配 */
    private static final int MIN_QUOTE_PREFIX = 6;

    private static final Pattern EN_WORD_PATTERN = Pattern.compile("[a-z0-9]{3,}");

    private static final Set<String> EN_STOP_WORDS = Set.of(
            "the", "and", "for", "with", "that", "this", "will", "should", "need", "have",
            "from", "into", "before", "after", "you", "your", "our", "are", "was", "were",
            "been", "can", "could", "would", "make", "sure", "please", "also", "about");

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

    private boolean locatable(String quote, String transcript) {
        if (transcript == null || transcript.isBlank()) {
            return true;
        }
        String trimmed = quote.trim();

        // 1. 快速精确前缀匹配
        for (int len = Math.min(12, trimmed.length()); len >= MIN_QUOTE_PREFIX; len--) {
            if (transcript.contains(trimmed.substring(0, len))) {
                return true;
            }
        }
        if (trimmed.length() < MIN_QUOTE_PREFIX && transcript.contains(trimmed)) {
            return true;
        }

        // 2. 归一化滑窗锚点匹配（兼容标点、大小写、空白与轻微头部润色）
        String normQuote = normalizeForMatch(trimmed);
        String normTranscript = normalizeForMatch(transcript);
        if (!normQuote.isEmpty() && !normTranscript.isEmpty()) {
            if (normQuote.length() < MIN_QUOTE_PREFIX) {
                if (normTranscript.contains(normQuote)) {
                    return true;
                }
            } else {
                int anchorLen = Math.min(10, normQuote.length());
                if (normTranscript.contains(normQuote.substring(0, anchorLen))) {
                    return true;
                }
                if (normQuote.length() >= 10) {
                    int midStart = Math.max(0, (normQuote.length() - anchorLen) / 2);
                    int tailStart = Math.max(0, normQuote.length() - anchorLen);
                    if (normTranscript.contains(normQuote.substring(midStart, midStart + anchorLen))
                            || normTranscript.contains(normQuote.substring(tailStart))) {
                        return true;
                    }
                }
            }
        }

        // 3. 英文/拉丁实词重叠率与连续两词校验
        return matchesEnglishTokens(trimmed, transcript);
    }

    private boolean matchesEnglishTokens(String quote, String transcript) {
        List<String> quoteWords = extractEnglishContentWords(quote);
        if (quoteWords.size() < 2) {
            return false;
        }
        Set<String> transcriptWordSet = new HashSet<>(extractAllLowerWords(transcript));
        if (transcriptWordSet.isEmpty()) {
            return false;
        }

        int hits = 0;
        for (String w : quoteWords) {
            if (transcriptWordSet.contains(w)) {
                hits++;
            }
        }
        double overlap = (double) hits / quoteWords.size();
        if (hits >= 2 && overlap >= 0.6) {
            return true;
        }

        // 检查连续两个实词短语是否直接出现在转写中
        String lowerTranscript = transcript.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}]+", " ");
        for (int i = 0; i + 1 < quoteWords.size(); i++) {
            String bigram = quoteWords.get(i) + " " + quoteWords.get(i + 1);
            if (lowerTranscript.contains(bigram)) {
                return true;
            }
        }
        return false;
    }

    private List<String> extractEnglishContentWords(String text) {
        List<String> words = new ArrayList<>();
        Matcher m = EN_WORD_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String w = m.group();
            if (!EN_STOP_WORDS.contains(w)) {
                words.add(w);
            }
        }
        return words;
    }

    private List<String> extractAllLowerWords(String text) {
        List<String> words = new ArrayList<>();
        Matcher m = EN_WORD_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            words.add(m.group());
        }
        return words;
    }

    private String normalizeForMatch(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replace("週", "周")
                .replace("禮", "礼")
                .replace("後", "后")
                .replace("個", "个")
                .replace("這", "这")
                .replace("聽", "听")
                .replace("號", "号")
                .replace("內", "内")
                .replaceAll("[\\s\\p{Punct}，。、；：？！“”‘’（）《》【】]+", "");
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
