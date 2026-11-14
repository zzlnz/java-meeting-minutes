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
        String s = dueText.replaceAll("\\s+", "")
                .replace("之前", "").replace("以前", "").replace("前", "");

        LocalDate baseDate = base.toLocalDate();

        if (s.contains("大后天")) {
            return at(baseDate.plusDays(3));
        }
        if (s.contains("后天")) {
            return at(baseDate.plusDays(2));
        }
        if (s.contains("明天") || s.contains("明日")) {
            return at(baseDate.plusDays(1));
        }
        if (s.contains("今天") || s.contains("今日")) {
            return at(baseDate);
        }

        Matcher m = DAYS_AFTER.matcher(s);
        if (m.find()) {
            return at(baseDate.plusDays(parseNumber(m.group(1))));
        }

        if (s.contains("一周内") || s.contains("一周以内") || s.contains("1周内")) {
            return at(baseDate.plusWeeks(1));
        }

        m = NEXT_NEXT_WEEK.matcher(s);
        if (m.find()) {
            return at(mondayOf(baseDate).plusWeeks(2).plusDays(weekIndex(m.group(1)) - 1));
        }
        m = NEXT_WEEK.matcher(s);
        if (m.find()) {
            return at(mondayOf(baseDate).plusWeeks(1).plusDays(weekIndex(m.group(1)) - 1));
        }
        m = THIS_WEEK.matcher(s);
        if (m.find()) {
            LocalDate d = mondayOf(baseDate).plusDays(weekIndex(m.group(1)) - 1);
            if (d.isBefore(baseDate)) {
                d = d.plusWeeks(1);
            }
            return at(d);
        }

        m = NEXT_MONTH_DAY.matcher(s);
        if (m.find()) {
            LocalDate nextMonth = baseDate.plusMonths(1);
            return at(nextMonth.withDayOfMonth(Math.min(parseNumber(m.group(1)), nextMonth.lengthOfMonth())));
        }
        m = THIS_MONTH_DAY.matcher(s);
        if (m.find()) {
            int day = Math.min(parseNumber(m.group(1)), baseDate.lengthOfMonth());
            LocalDate d = baseDate.withDayOfMonth(day);
            return at(d.isBefore(baseDate) ? d.plusMonths(1) : d);
        }

        m = ABS_MONTH_DAY.matcher(s);
        if (m.find()) {
            int month = Integer.parseInt(m.group(1));
            int day = Integer.parseInt(m.group(2));
            if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                LocalDate d = LocalDate.of(baseDate.getYear(), month,
                        Math.min(day, LocalDate.of(baseDate.getYear(), month, 1).lengthOfMonth()));
                return at(d.isBefore(baseDate) ? d.plusYears(1) : d);
            }
        }

        if (s.contains("月底") || s.contains("月末")) {
            return at(baseDate.with(TemporalAdjusters.lastDayOfMonth()));
        }
        if (s.contains("下月初")) {
            return at(baseDate.plusMonths(1).withDayOfMonth(1));
        }

        m = BARE_DAY.matcher(s);
        if (m.find()) {
            int day = Math.min(parseNumber(m.group(1)), baseDate.lengthOfMonth());
            LocalDate d = baseDate.withDayOfMonth(day);
            return at(d.isBefore(baseDate) ? d.plusMonths(1) : d);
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
