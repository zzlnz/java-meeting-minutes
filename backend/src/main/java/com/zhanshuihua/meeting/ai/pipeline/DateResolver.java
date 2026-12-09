package com.zhanshuihua.meeting.ai.pipeline;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日期换算全部由代码做，模型只负责抄原文。
 * 支持普通话、粤语口语（听日/后日/礼拜/呢个礼拜/下礼拜）以及英文日期表达。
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

    // 英文日期正则
    private static final Pattern EN_ISO_DATE = Pattern.compile("\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b");
    private static final Pattern EN_SLASH_DATE = Pattern.compile("\\b(\\d{1,2})/(\\d{1,2})\\b");
    private static final Pattern EN_IN_DAYS = Pattern.compile(
            "\\b(?:in|within)\\s+(\\d+|a|an|one|two|three|four|five|six|seven|eight|nine|ten)\\s+days?\\b");
    private static final Pattern EN_IN_WEEKS = Pattern.compile(
            "\\b(?:in|within)\\s+(\\d+|a|an|one|two|three|four)\\s+weeks?\\b");
    private static final Pattern EN_NEXT_WEEKDAY = Pattern.compile(
            "\\bnext\\s+(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\\b");
    private static final Pattern EN_WEEKDAY = Pattern.compile(
            "\\b(?:(?:this|by|before|on)\\s+)?(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thur|thurs|thu|friday|fri|saturday|sat|sunday|sun)\\b");
    private static final Pattern EN_MONTH_DAY_FIRST = Pattern.compile(
            "\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b");
    private static final Pattern EN_DAY_MONTH_FIRST = Pattern.compile(
            "\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\b");

    private static final Map<String, Integer> EN_NUMBER_WORDS = Map.ofEntries(
            Map.entry("a", 1), Map.entry("an", 1), Map.entry("one", 1),
            Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4),
            Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7),
            Map.entry("eight", 8), Map.entry("nine", 9), Map.entry("ten", 10));

    public LocalDateTime resolve(String dueText, LocalDateTime base) {
        if (dueText == null || dueText.isBlank() || base == null) {
            return null;
        }
        LocalDate baseDate = base.toLocalDate();

        LocalDateTime zhResult = resolveChineseAndCantonese(dueText, baseDate);
        if (zhResult != null) {
            return zhResult;
        }

        return resolveEnglish(dueText, baseDate);
    }

    private LocalDateTime resolveChineseAndCantonese(String dueText, LocalDate baseDate) {
        String normalizedText = normalizeCantoneseAndTraditional(dueText);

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

    private String normalizeCantoneseAndTraditional(String raw) {
        String s = raw.replaceAll("\\s+", "")
                .replace("週", "周")
                .replace("號", "号")
                .replace("內", "内")
                .replace("後", "后")
                .replace("個", "个")
                .replace("這", "这")
                .replace("聽", "听")
                .replace("禮", "礼")
                .replace("兩", "二");
        s = s.replace("下班之前", "")
                .replace("下班前", "")
                .replace("收工前", "")
                .replace("之前", "")
                .replace("以前", "")
                .replace("前", "");
        s = s.replace("大后日", "大后天")
                .replace("后日", "后天")
                .replace("听日", "明天")
                .replace("下下个礼拜", "下下周")
                .replace("下下礼拜", "下下周")
                .replace("下个礼拜", "下周")
                .replace("下礼拜", "下周")
                .replace("呢个礼拜", "本周")
                .replace("今个礼拜", "本周")
                .replace("本礼拜", "本周")
                .replace("这礼拜", "本周")
                .replace("礼拜", "星期")
                .replace("呢个月", "本月")
                .replace("今个月", "本月");
        return s;
    }

    private LocalDateTime resolveEnglish(String dueText, LocalDate baseDate) {
        String lower = dueText.trim().toLowerCase(Locale.ROOT);

        Matcher m = EN_ISO_DATE.matcher(lower);
        if (m.find()) {
            int y = Integer.parseInt(m.group(1));
            int mo = Integer.parseInt(m.group(2));
            int d = Integer.parseInt(m.group(3));
            if (mo >= 1 && mo <= 12 && d >= 1 && d <= 31) {
                int maxDay = LocalDate.of(y, mo, 1).lengthOfMonth();
                return at(LocalDate.of(y, mo, Math.min(d, maxDay)));
            }
        }

        if (lower.contains("day after tomorrow")) {
            return at(baseDate.plusDays(2));
        }
        if (lower.contains("tomorrow")) {
            return at(baseDate.plusDays(1));
        }
        if (lower.contains("today") || lower.contains("tonight")
                || lower.contains("end of day") || lower.matches(".*\\beod\\b.*")) {
            return at(baseDate);
        }

        m = EN_IN_DAYS.matcher(lower);
        if (m.find()) {
            return at(baseDate.plusDays(parseEnglishNumber(m.group(1))));
        }

        m = EN_IN_WEEKS.matcher(lower);
        if (m.find()) {
            return at(baseDate.plusWeeks(parseEnglishNumber(m.group(1))));
        }

        if (lower.contains("end of week") || lower.contains("end of the week")
                || lower.matches(".*\\beow\\b.*")) {
            LocalDate friday = mondayOf(baseDate).plusDays(4);
            if (friday.isBefore(baseDate)) {
                friday = friday.plusWeeks(1);
            }
            return at(friday);
        }

        if (lower.contains("end of month") || lower.contains("end of the month")
                || lower.matches(".*\\beom\\b.*")) {
            return at(baseDate.with(TemporalAdjusters.lastDayOfMonth()));
        }

        m = EN_NEXT_WEEKDAY.matcher(lower);
        if (m.find()) {
            int idx = englishWeekdayIndex(m.group(1));
            return at(mondayOf(baseDate).plusWeeks(1).plusDays(idx - 1));
        }

        m = EN_WEEKDAY.matcher(lower);
        if (m.find()) {
            int idx = englishWeekdayIndex(m.group(1));
            LocalDate date = mondayOf(baseDate).plusDays(idx - 1);
            if (date.isBefore(baseDate)) {
                date = date.plusWeeks(1);
            }
            return at(date);
        }

        m = EN_MONTH_DAY_FIRST.matcher(lower);
        if (m.find()) {
            int mo = englishMonthIndex(m.group(1));
            int d = Integer.parseInt(m.group(2));
            return at(upcomingMonthDay(baseDate, mo, d));
        }

        m = EN_DAY_MONTH_FIRST.matcher(lower);
        if (m.find()) {
            int d = Integer.parseInt(m.group(1));
            int mo = englishMonthIndex(m.group(2));
            return at(upcomingMonthDay(baseDate, mo, d));
        }

        m = EN_SLASH_DATE.matcher(lower);
        if (m.find()) {
            int mo = Integer.parseInt(m.group(1));
            int d = Integer.parseInt(m.group(2));
            if (mo >= 1 && mo <= 12 && d >= 1 && d <= 31) {
                return at(upcomingMonthDay(baseDate, mo, d));
            }
        }

        return null;
    }

    private LocalDate upcomingMonthDay(LocalDate baseDate, int month, int day) {
        int clampedDay = Math.min(Math.max(day, 1), LocalDate.of(baseDate.getYear(), month, 1).lengthOfMonth());
        LocalDate date = LocalDate.of(baseDate.getYear(), month, clampedDay);
        if (date.isBefore(baseDate)) {
            int nextYear = baseDate.getYear() + 1;
            int nextClamped = Math.min(Math.max(day, 1), LocalDate.of(nextYear, month, 1).lengthOfMonth());
            date = LocalDate.of(nextYear, month, nextClamped);
        }
        return date;
    }

    private int parseEnglishNumber(String token) {
        if (token.matches("\\d+")) {
            return Integer.parseInt(token);
        }
        return EN_NUMBER_WORDS.getOrDefault(token, 1);
    }

    private int englishWeekdayIndex(String w) {
        if (w.startsWith("mon")) return 1;
        if (w.startsWith("tue")) return 2;
        if (w.startsWith("wed")) return 3;
        if (w.startsWith("thu")) return 4;
        if (w.startsWith("fri")) return 5;
        if (w.startsWith("sat")) return 6;
        return 7;
    }

    private int englishMonthIndex(String m) {
        if (m.startsWith("jan")) return 1;
        if (m.startsWith("feb")) return 2;
        if (m.startsWith("mar")) return 3;
        if (m.startsWith("apr")) return 4;
        if (m.startsWith("may")) return 5;
        if (m.startsWith("jun")) return 6;
        if (m.startsWith("jul")) return 7;
        if (m.startsWith("aug")) return 8;
        if (m.startsWith("sep")) return 9;
        if (m.startsWith("oct")) return 10;
        if (m.startsWith("nov")) return 11;
        return 12;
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
