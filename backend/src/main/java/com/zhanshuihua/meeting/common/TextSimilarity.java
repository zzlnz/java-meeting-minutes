package com.zhanshuihua.meeting.common;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 中文近似重复判定：字符二元组 Jaccard 相似度。
 * 阈值 0.60 取自全库 8 场会议实测——真不同的待办对最高 0.24，
 * 干净的真重复对最低 0.719，0.54~0.71 之间为空档。
 * 低于 0.60 的近似对（如「输出需求说明书」与「输出需求说明书和操作手册」）
 * 各自含有对方没有的信息，合并会丢内容，故不判为重复。
 */
public final class TextSimilarity {

    public static final double NEAR_DUPLICATE_THRESHOLD = 0.60;
    private static final int MIN_CORE_LENGTH = 6;
    private static final int MIN_CONTAINMENT_LENGTH = 12;
    private static final double MIN_PREFIX_COVERAGE = 0.80;
    private static final List<String> PURPOSE_MARKERS = List.of("避免", "确保", "以免", "防止", "以保证");

    private TextSimilarity() {
    }

    public static boolean isNearDuplicate(String a, String b) {
        String left = normalize(a);
        String right = normalize(b);
        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }
        return bigramJaccard(left, right) >= NEAR_DUPLICATE_THRESHOLD;
    }

    /**
     * 剥离已知人名前缀与尾部目的从句后再做近似重复判定，
     * 并对较长精简核心的连续包含/高覆盖前缀判重，
     * 用于拦截“张三负责对接…”“精简版 vs 扩写版”等同类同义待办。
     */
    public static boolean isNearDuplicate(String a, String b, Collection<String> knownNames) {
        if (isNearDuplicate(a, b)) {
            return true;
        }
        String left = stripForCompare(a, knownNames);
        String right = stripForCompare(b, knownNames);
        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }
        if (bigramJaccard(left, right) >= NEAR_DUPLICATE_THRESHOLD) {
            return true;
        }
        return isCoreContained(left, right);
    }

    private static boolean isCoreContained(String left, String right) {
        String shorter = left.length() <= right.length() ? left : right;
        String longer = left.length() <= right.length() ? right : left;
        if (shorter.length() >= MIN_CONTAINMENT_LENGTH && longer.contains(shorter)) {
            return true;
        }
        int prefix = 0;
        int limit = shorter.length();
        while (prefix < limit && left.charAt(prefix) == right.charAt(prefix)) {
            prefix++;
        }
        return prefix >= MIN_CONTAINMENT_LENGTH && (double) prefix / limit >= MIN_PREFIX_COVERAGE;
    }

    private static String stripForCompare(String text, Collection<String> knownNames) {
        String s = normalize(text);
        if (s.isEmpty()) {
            return s;
        }
        if (knownNames != null && !knownNames.isEmpty()) {
            List<String> sortedNames = knownNames.stream()
                    .map(TextSimilarity::normalize)
                    .filter(name -> !name.isEmpty())
                    .distinct()
                    .sorted(Comparator.comparingInt(String::length).reversed())
                    .toList();
            for (String name : sortedNames) {
                if (s.startsWith(name) && s.length() > name.length()) {
                    s = s.substring(name.length());
                    break;
                }
            }
        }
        int cut = -1;
        for (String marker : PURPOSE_MARKERS) {
            int idx = s.indexOf(marker);
            if (idx >= MIN_CORE_LENGTH && (cut < 0 || idx < cut)) {
                cut = idx;
            }
        }
        return cut >= 0 ? s.substring(0, cut) : s;
    }

    private static double bigramJaccard(String left, String right) {
        Set<String> a = bigrams(left);
        Set<String> b = bigrams(right);
        Set<String> intersection = new HashSet<>(a);
        intersection.retainAll(b);
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        return union.isEmpty() ? 0 : (double) intersection.size() / union.size();
    }

    private static Set<String> bigrams(String s) {
        Set<String> grams = new HashSet<>();
        if (s.length() < 2) {
            grams.add(s);
            return grams;
        }
        for (int i = 0; i + 2 <= s.length(); i++) {
            grams.add(s.substring(i, i + 2));
        }
        return grams;
    }

    /** 只保留汉字与字母数字，中英文标点与空白一律剔除。 */
    private static String normalize(String s) {
        return s == null ? "" : s.replaceAll("[^\\p{IsHan}\\p{Alnum}]", "");
    }
}