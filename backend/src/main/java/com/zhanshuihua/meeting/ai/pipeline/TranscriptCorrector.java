package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * ASR 领域术语纠错。
 *
 * 本地 whisper 对中文同音字容易听错（联调→连条、待办→代办、鉴权→健全、王五→网五）。
 * 这里用会议场景的高频词表做确定性替换，替换后再交给大模型，避免错字被模型继续放大。
 *
 * 词表外置在 ai.corrections，来源是实测：比对同一任务的 TRANSCRIBE_RAW 与 TRANSCRIBE
 * 产物，量出模型真正错哪些词，再据此补表。实测方法与命中率见 docs/AI纠错基线.md。
 *
 * 替换用单遍扫描而不是逐条 replace：逐条替换时，短词规则会破坏长词规则刚产生的输出
 * （先把「买点」改成「埋点」，再被「点」规则改坏）。单遍扫描每个位置只匹配一次，
 * 也不会产生「A→B、B→C」的级联替换，行为可预测。
 *
 * 纯字符串替换有天然边界：像「用力」这种既是错字又是正常词的片段治不了，得靠 ASR 侧热词。
 */
@Slf4j
@Component
public class TranscriptCorrector {

    private final Map<String, String> rules;
    private final Pattern pattern;

    public TranscriptCorrector(AiProperties props) {
        Map<String, String> parsed = new LinkedHashMap<>();
        List<String> configured = props.getCorrections();
        if (configured != null) {
            for (String entry : configured) {
                if (entry == null) {
                    continue;
                }
                int split = entry.indexOf('=');
                if (split <= 0 || split == entry.length() - 1) {
                    log.warn("跳过格式错误的纠错词条：{}", entry);
                    continue;
                }
                parsed.put(entry.substring(0, split).trim(), entry.substring(split + 1).trim());
            }
        }
        if (parsed.isEmpty()) {
            log.warn("未配置 ai.corrections，ASR 同音字纠错将不生效");
            this.rules = Map.of();
            this.pattern = null;
            return;
        }
        // 同一位置上长词优先：正则交替按书写顺序尝试，所以错词按长度降序拼进 pattern
        List<String> keys = parsed.keySet().stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .toList();
        this.rules = Map.copyOf(parsed);
        this.pattern = Pattern.compile(keys.stream()
                .map(Pattern::quote)
                .collect(Collectors.joining("|")));
        log.info("ASR 纠错词表加载完成，共 {} 条", rules.size());
    }

    public String correct(String text) {
        if (text == null || text.isEmpty() || pattern == null) {
            return text;
        }
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(rules.get(matcher.group())));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
