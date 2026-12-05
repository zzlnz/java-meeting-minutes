package com.zhanshuihua.meeting.ai.pipeline;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日期换算全部由代码做，模型只负责抄原文（基线里模型把“下周一”算成了 +1 天）。
 */
@Component
public class DateResolver {

    private static final Pattern DAYS_AFTER = Pattern.compile("([0-9一二三四五六七八九十]+)天[后内]");
    private static final Pattern NEXT_NEXT_WEEK = Pattern.compile("下下周([一二三四五六日天])");
    private static final Pattern NEXT_WEEK = Pattern.compile("下周([一二三四五六日天])");
    private static final Pattern THIS_WEEK = Pattern.compile("(?:本周|这周|周|星期)([一二三四五六日天])");
    private static final Pattern NEXT_MONTH_DAY = Pattern.compile("下个?月([0-9一二三四五六七八九十]+)[号日]");
    private static final Pattern THIS_MONTH_DAY = Pattern.compile("(?:本月|这个月|这月)([0-9一二三四五六七八九十]+)[号日]");
    private static final Pattern ABS_MONTH_DAY = Pattern.compile("(\\d{1,2})月(\\d{1,2})[号日]");
    private static final Pattern BARE_DAY = Pattern.compile("([0-9一二三四五六七八九十]+)[号日]");

    public LocalDateTime resolve(String dueText, LocalDateTime base) {
        if (dueText == null || dueText.isBlank() || base == null) {
            return null;
        }
        String normalizedText = dueText.replaceAll("\\s+", "")
                .replace("之前", "").replace("以前", "").replace("前", "");

        LocalDate baseDate = base.toLocalDate();

        if (normalizedText.contains("大后天")) {
            return at(baseDate.plusDays(3));
        }
        if (normalizedText.contains("后天")) {
            return at(baseDate.plusDays(2));
        }
        if (normalizedText.contains("明天") || normalizedText.contains("明日")) {
            return at(baseDate.plusDays(1));
        }
        if (normalizedText.contains("今天") || normalizedText.contains("今日")) {
            return at(baseDate);
        }

        Matcher matcher = DAYS_AFTER.matcher(normalizedText);
        if (matcher.find()) {
            return at(baseDate.plusDays(parseNumber(matcher.group(1))));
        }

        if (normalizedText.contains("一周内") || normalizedText.contains("一周以内") || normalizedText.contains("1周内")) {
            return at(baseDate.plusWeeks(1));
        }

        matcher = NEXT_NEXT_WEEK.matcher(normalizedText);
        if (matcher.find()) {
            return at(mondayOf(baseDate).plusWeeks(2).plusDays(weekIndex(matcher.group(1)) - 1));
        }
        matcher = NEXT_WEEK.matcher(normalizedText);
        if (matcher.find()) {
            return at(mondayOf(baseDate).plusWeeks(1).plusDays(weekIndex(matcher.group(1)) - 1));
        }
        matcher = THIS_WEEK.matcher(normalizedText);
        if (matcher.find()) {
            LocalDate date = mondayOf(baseDate).plusDays(weekIndex(matcher.group(1)) - 1);
            if (date.isBefore(baseDate)) {
                date = date.plusWeeks(1);
            }
            return at(date);
        }

        matcher = NEXT_MONTH_DAY.matcher(normalizedText);
        if (matcher.find()) {
            LocalDate nextMonth = baseDate.plusMonths(1);
            return at(nextMonth.withDayOfMonth(Math.min(parseNumber(matcher.group(1)), nextMonth.lengthOfMonth())));
        }
        matcher = THIS_MONTH_DAY.matcher(normalizedText);
        if (matcher.find()) {
            int day = Math.min(parseNumber(matcher.group(1)), baseDate.lengthOfMonth());
            LocalDate date = baseDate.withDayOfMonth(day);
            return at(date.isBefore(baseDate) ? date.plusMonths(1) : date);
        }

        matcher = ABS_MONTH_DAY.matcher(normalizedText);
        if (matcher.find()) {
            int month = Integer.parseInt(matcher.group(1));
            int day = Integer.parseInt(matcher.group(2));
            if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                LocalDate date = LocalDate.of(baseDate.getYear(), month,
                        Math.min(day, LocalDate.of(baseDate.getYear(), month, 1).lengthOfMonth()));
                return at(date.isBefore(baseDate) ? date.plusYears(1) : date);
            }
        }

        if (normalizedText.contains("月底") || normalizedText.contains("月末")) {
            return at(baseDate.with(TemporalAdjusters.lastDayOfMonth()));
        }
        if (normalizedText.contains("下月初")) {
            return at(baseDate.plusMonths(1).withDayOfMonth(1));
        }

        matcher = BARE_DAY.matcher(normalizedText);
        if (matcher.find()) {
            int day = Math.min(parseNumber(matcher.group(1)), baseDate.lengthOfMonth());
            LocalDate date = baseDate.withDayOfMonth(day);
            return at(date.isBefore(baseDate) ? date.plusMonths(1) : date);
        }

        return null;
    }

    private LocalDateTime at(LocalDate date) {
        return date.atTime(18, 0);
    }

    private LocalDate mondayOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private int weekIndex(String cn) {
        return switch (cn) {
            case "一" -> 1;
            case "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            default -> 7;   // 日 / 天
        };
    }

    private int parseNumber(String text) {
        if (text.matches("\\d+")) {
            return Integer.parseInt(text);
        }
        if (text.equals("十")) {
            return 10;
        }
        int tenIdx = text.indexOf('十');
        if (tenIdx >= 0) {
            int tens = tenIdx == 0 ? 1 : singleDigit(text.charAt(0));
            int ones = tenIdx == text.length() - 1 ? 0 : singleDigit(text.charAt(text.length() - 1));
            return tens * 10 + ones;
        }
        return singleDigit(text.charAt(0));
    }

    private int singleDigit(char c) {
        String digits = "零一二三四五六七八九";
        int idx = digits.indexOf(c);
        return idx < 0 ? 0 : idx;
    }
}
