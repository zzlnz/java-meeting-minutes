package com.zhanshuihua.meeting.ai.pipeline;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 人名对齐 + 反臆造校验。
 * 规则优先级：
 * 1. 模型给的姓名必须在参会人白名单里；
 * 2. quote 里出现该姓名 -> 直接采信；
 * 3. quote 没有但整篇原文出现过 -> 采信但标记“建议复核”（可能是模型跨句推断）；
 * 4. 原文完全没出现 -> 判定为臆造，置空待指派；
 * 5. 模型没给姓名时，才用“姓名+标点”紧邻 quote 的上下文兜底。
 */
@Component
public class AssigneeResolver {

    public record Resolved(Long userId, String name, boolean needReview, String reason) {
    }

    public Resolved resolve(String rawName, String quote, List<UserRef> whitelist) {
        return resolve(rawName, quote, whitelist, null);
    }

    public Resolved resolve(String rawName, String quote, List<UserRef> whitelist, String transcript) {
        String name = rawName == null ? "" : rawName.trim()
                .replace("老师", "")
                .replace("同学", "")
                .replace("经理", "")
                .trim();

        if (name.isEmpty() || "我".equals(name) || "自己".equals(name) || "本人".equals(name)) {
            Resolved ctx = resolveByContext(quote, whitelist, transcript);
            if (ctx != null) {
                return ctx;
            }
            return new Resolved(null, null, true,
                    name.isEmpty() ? "原文未点名负责人" : "原文只说“我”，无法确定具体人");
        }

        UserRef hit = whitelist.stream()
                .filter(u -> u.name().equals(name))
                .findFirst()
                .orElse(null);
        if (hit == null) {
            hit = whitelist.stream()
                    .filter(u -> name.contains(u.name()))
                    .findFirst()
                    .orElse(null);
        }
        if (hit == null) {
            return new Resolved(null, null, true, "不在参会人白名单：" + rawName);
        }

        if (quote != null && quote.contains(hit.name())) {
            return new Resolved(hit.id(), hit.name(), false, null);
        }
        if (transcript != null && transcript.contains(hit.name())) {
            return new Resolved(hit.id(), hit.name(), true,
                    "姓名在原文出现，但依据句未包含，建议人工复核");
        }
        return new Resolved(null, null, true, "原文未出现“" + hit.name() + "”，疑似模型臆造");
    }

    /**
     * 只在模型没填负责人时兜底：找 quote 在原文中的位置，往前看 25 字，
     * 出现“姓名+逗号/顿号/冒号”的点名结构才认，避免跨句误判。
     */
    private Resolved resolveByContext(String quote, List<UserRef> whitelist, String transcript) {
        if (quote == null || transcript == null || quote.isBlank()) {
            return null;
        }
        int idx = -1;
        String q = quote.trim();
        for (int len = Math.min(12, q.length()); len >= 6; len--) {
            idx = transcript.indexOf(q.substring(0, len));
            if (idx >= 0) {
                break;
            }
        }
        if (idx < 0) {
            return null;
        }
        int from = Math.max(0, idx - 25);
        String window = transcript.substring(from, idx);

        UserRef best = null;
        int bestPos = -1;
        for (UserRef u : whitelist) {
            int pos = window.lastIndexOf(u.name());
            if (pos < 0 || pos <= bestPos) {
                continue;
            }
            int after = pos + u.name().length();
            String tail = window.substring(after, Math.min(window.length(), after + 2));
            if (!tail.startsWith("，") && !tail.startsWith(",")
                    && !tail.startsWith("：") && !tail.startsWith(":")
                    && !tail.startsWith("、")) {
                continue;
            }
            best = u;
            bestPos = pos;
        }
        if (best == null) {
            return null;
        }
        return new Resolved(best.id(), best.name(), false, "上下文点名：" + best.name());
    }
}
