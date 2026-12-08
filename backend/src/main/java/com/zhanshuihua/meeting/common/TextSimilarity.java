package com.zhanshuihua.meeting.common;

import java.util.HashSet;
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