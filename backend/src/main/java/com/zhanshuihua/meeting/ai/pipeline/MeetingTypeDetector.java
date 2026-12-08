package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.ai.llm.LlmClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 会议类型的证据门控：规则先判，模型只能确认或降级，规则说了算。
 *
 * 现状是类型完全由用户在建会时选定，流水线无条件相信。选错类型的后果不是报错，
 * 而是整份纪要套了错误的结构（比如把周会按评审会输出）。所以这里加一道门：
 * 用户选的类型如果找不到对应证据，就降级回通用模板。
 *
 * 关键约束：模型不能把通用会议升级成特定类型，只能对规则已经认定的类型投反对票。
 * 这样即使模型判错，最坏结果也只是退回通用结构，不会套上一个更错的模板。
 *
 * 词表与 PromptTemplates.templateInstruction 的四个分支一一对应，改一处必须同步另一处。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MeetingTypeDetector {

    /** 送进模型复核的转写开头长度，避免长会议把上下文撑爆 */
    private static final int MODEL_TRANSCRIPT_LIMIT = 1500;

    /** 规则至少要命中这么多证据词才认这个类型 */
    private static final int MIN_EVIDENCE = 2;

    /** 标题里的命中权重高于正文 */
    private static final int TITLE_WEIGHT = 3;

    private final LlmClient llmClient;

    // 与 PromptTemplates.templateInstruction:64-67 的四个分支对应
    private static final Map<String, List<String>> EVIDENCE = Map.of(
            "REVIEW", List.of("评审", "验收", "上线", "方案", "风险", "待确认", "结论"),
            "WEEKLY", List.of("周会", "本周", "下周", "进展", "阻塞", "计划", "汇报"),
            "ONE_ON_ONE", List.of("一对一", "1对1", "1:1", "绩效", "反馈", "个人", "承诺"),
            "RETRO", List.of("复盘", "回顾", "改进", "根因", "问题", "动作"));

    public record Detection(String finalType, String chosenType, String ruleVerdict,
                            String modelVerdict, String reason) {
    }

    /**
     * @param chosenType 用户建会时选的类型
     * @param transcript 原始转写，可为空（此时不做门控）
     */
    public Detection detect(String chosenType, String title, String transcript) {
        String chosen = normalize(chosenType);
        if ("GENERAL".equals(chosen) || transcript == null || transcript.isBlank()) {
            return new Detection(chosen, chosen, "SKIPPED", "SKIPPED", "通用类型或无转写，不做门控");
        }

        int score = evidenceScore(chosen, title, transcript);
        if (score < MIN_EVIDENCE) {
            return new Detection("GENERAL", chosen, "NO_EVIDENCE", "SKIPPED",
                    "未找到「" + chosen + "」类型的证据词（命中 " + score + " 个），降级为通用");
        }

        String modelVerdict = askModel(chosen, title, transcript);
        if ("DOWNGRADE".equals(modelVerdict)) {
            return new Detection("GENERAL", chosen, "HAS_EVIDENCE", modelVerdict,
                    "规则命中 " + score + " 个证据词，但模型复核认为证据不足，降级为通用");
        }
        return new Detection(chosen, chosen, "HAS_EVIDENCE", modelVerdict,
                "规则命中 " + score + " 个证据词，模型复核：" + modelVerdict);
    }

    int evidenceScore(String type, String title, String transcript) {
        List<String> words = EVIDENCE.get(type);
        if (words == null) {
            return 0;
        }
        int score = 0;
        String safeTitle = title == null ? "" : title;
        for (String word : words) {
            if (safeTitle.contains(word)) {
                score += TITLE_WEIGHT;
            }
            if (transcript.contains(word)) {
                score++;
            }
        }
        return score;
    }

    /** 模型只能回答 CONFIRM 或 DOWNGRADE；任何异常都按"不反对"处理，规则照常生效 */
    private String askModel(String type, String title, String transcript) {
        try {
            String excerpt = transcript.length() > MODEL_TRANSCRIPT_LIMIT
                    ? transcript.substring(0, MODEL_TRANSCRIPT_LIMIT)
                    : transcript;
            String system = "你是会议类型复核助手。只回答 CONFIRM 或 DOWNGRADE，不要解释。"
                    + "CONFIRM 表示这份转写确实具备该类型的特征；DOWNGRADE 表示证据不足。";
            String user = "候选类型：" + type + "\n会议标题：" + (title == null ? "" : title)
                    + "\n转写开头：\n" + excerpt;
            String answer = llmClient.chat(system, user).getContent();
            if (answer == null) {
                return "ERROR";
            }
            return answer.toUpperCase().contains("DOWNGRADE") ? "DOWNGRADE" : "CONFIRM";
        } catch (Exception e) {
            log.warn("会议类型模型复核失败，按规则结果处理：{}", e.getMessage());
            return "ERROR";
        }
    }

    private String normalize(String type) {
        if (type == null || type.isBlank()) {
            return "GENERAL";
        }
        String upper = type.trim().toUpperCase();
        return EVIDENCE.containsKey(upper) ? upper : "GENERAL";
    }
}
