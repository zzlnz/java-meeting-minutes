package com.zhanshuihua.meeting.ai.pipeline;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 人名对齐 + 反臆造校验。
 * 规则优先级：
 * 1. 模型给的姓名（中文或对应英文/拼音账号）必须在参会人白名单里；
 * 2. quote 里出现该姓名或其拼音/账号 -> 直接采信；
 * 3. quote 没有但整篇原文出现过 -> 采信但标记“建议复核”（可能是模型跨句推断）；
 * 4. 原文完全没出现 -> 判定为臆造，置空待指派；
 * 5. 模型没给姓名时，才用“姓名+标点”紧邻 quote 的上下文兜底。
 */
@Component
public class AssigneeResolver {

    private static final Pattern LATIN_WORD_PATTERN = Pattern.compile("[a-z0-9]+");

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

        String lowerName = name.toLowerCase(Locale.ROOT);
        if (name.isEmpty() || "我".equals(name) || "自己".equals(name) || "本人".equals(name)
                || "i".equals(lowerName) || "me".equals(lowerName) || "myself".equals(lowerName)) {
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
            hit = whitelist.stream()
                    .filter(u -> matchesAccountToken(name, u.account()))
                    .findFirst()
                    .orElse(null);
        }
        if (hit == null) {
            return new Resolved(null, null, true, "不在参会人白名单：" + rawName);
        }

        if (matchesUserInText(quote, hit)) {
            return new Resolved(hit.id(), hit.name(), false, null);
        }
        if (matchesUserInText(transcript, hit)) {
            return new Resolved(hit.id(), hit.name(), true,
                    "姓名在原文出现，但依据句未包含，建议人工复核");
        }
        return new Resolved(null, null, true, "原文未出现“" + hit.name() + "”，疑似模型臆造");
    }

    static boolean matchesUserInText(String text, UserRef user) {
        if (text == null || text.isBlank() || user == null) {
            return false;
        }
        if (user.name() != null && !user.name().isBlank() && text.contains(user.name())) {
            return true;
        }
        return matchesAccountToken(text, user.account());
    }

    static boolean matchesAccountToken(String text, String account) {
        if (text == null || text.isBlank() || account == null) {
            return false;
        }
        String acc = account.trim().toLowerCase(Locale.ROOT);
        if (acc.length() < 2) {
            return false;
        }
        List<String> words = extractLatinWords(text);
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            if (w.equals(acc)) {
                return true;
            }
            if (acc.length() >= 4 && i + 1 < words.size() && (w + words.get(i + 1)).equals(acc)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> extractLatinWords(String text) {
        List<String> words = new ArrayList<>();
        Matcher m = LATIN_WORD_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            words.add(m.group());
        }
        return words;
    }

    /**
     * 只在模型没填负责人时兜底：找 quote 在原文中的位置，往前看 25 字，
     * 出现“姓名/拼音+逗号/顿号/冒号”的点名结构才认，避免跨句误判。
     */
    private Resolved resolveByContext(String quote, List<UserRef> whitelist, String transcript) {
        if (quote == null || transcript == null || quote.isBlank()) {
            return null;
        }
        int idx = locateQuoteStart(quote.trim(), transcript);
        if (idx < 0) {
            return null;
        }
        int from = Math.max(0, idx - 25);
        String window = transcript.substring(from, idx);

        UserRef best = null;
        int bestPos = -1;
        for (UserRef u : whitelist) {
            int pos = window.lastIndexOf(u.name());
            if (pos >= 0 && pos > bestPos) {
                int after = pos + u.name().length();
                String tail = window.substring(after, Math.min(window.length(), after + 2));
                if (hasCalloutPunctuation(tail)) {
                    best = u;
                    bestPos = pos;
                }
            }
        }
        if (best == null) {
            for (UserRef u : whitelist) {
                if (matchesAccountToken(window, u.account())) {
                    best = u;
                    break;
                }
            }
        }
        if (best == null) {
            return null;
        }
        return new Resolved(best.id(), best.name(), false, "上下文点名：" + best.name());
    }

    private int locateQuoteStart(String q, String transcript) {
        for (int len = Math.min(12, q.length()); len >= 6; len--) {
            int idx = transcript.indexOf(q.substring(0, len));
            if (idx >= 0) {
                return idx;
            }
        }
        String lowerTranscript = transcript.toLowerCase(Locale.ROOT);
        String lowerQ = q.toLowerCase(Locale.ROOT);
        for (int len = Math.min(12, lowerQ.length()); len >= 6; len--) {
            int idx = lowerTranscript.indexOf(lowerQ.substring(0, len));
            if (idx >= 0) {
                return idx;
            }
        }
        return -1;
    }

    private boolean hasCalloutPunctuation(String tail) {
        return tail.startsWith("，") || tail.startsWith(",")
                || tail.startsWith("：") || tail.startsWith(":")
                || tail.startsWith("、");
    }
}
