package com.zhanshuihua.meeting.ai.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@DisplayName("DateResolver 日期换算")
class DateResolverTest {

    /** 2026-11-14 是周六，便于验证“本周已过顺延到下周” */
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 14, 12, 0);

    private final DateResolver resolver = new DateResolver();

    @Test
    @DisplayName("明天换算为次日 18 点")
    void resolveTomorrow() {
        assertEquals(LocalDateTime.of(2026, 11, 15, 18, 0), resolver.resolve("明天", BASE));
    }

    @Test
    @DisplayName("N 天后按天数顺延")
    void resolveDaysAfter() {
        assertEquals(LocalDateTime.of(2026, 11, 17, 18, 0), resolver.resolve("3天后", BASE));
    }

    @Test
    @DisplayName("中文数字的天数也能解析")
    void resolveChineseDaysWithin() {
        assertEquals(LocalDateTime.of(2026, 11, 17, 18, 0), resolver.resolve("三天内", BASE));
    }

    @Test
    @DisplayName("下周一按下一周周一计算")
    void resolveNextWeekMonday() {
        assertEquals(LocalDateTime.of(2026, 11, 16, 18, 0), resolver.resolve("下周一", BASE));
    }

    @Test
    @DisplayName("本周已过去的工作日顺延到下周")
    void resolveThisWeekPastDayRollsToNextWeek() {
        assertEquals(LocalDateTime.of(2026, 11, 18, 18, 0), resolver.resolve("本周三", BASE));
    }

    @Test
    @DisplayName("下个月按目标月份计算")
    void resolveNextMonthDay() {
        assertEquals(LocalDateTime.of(2026, 12, 15, 18, 0), resolver.resolve("下个月15号", BASE));
    }

    @Test
    @DisplayName("绝对月日已过时顺延到下一年")
    void resolveAbsoluteDateRollsToNextYear() {
        assertEquals(LocalDateTime.of(2027, 1, 5, 18, 0), resolver.resolve("1月5号", BASE));
    }

    @Test
    @DisplayName("月底取当月最后一天")
    void resolveMonthEnd() {
        assertEquals(LocalDateTime.of(2026, 11, 30, 18, 0), resolver.resolve("月底", BASE));
    }

    @Test
    @DisplayName("裸日期已过时顺延到下个月")
    void resolveBareDayRollsToNextMonth() {
        assertEquals(LocalDateTime.of(2026, 12, 15, 18, 0),
                resolver.resolve("15号", LocalDateTime.of(2026, 11, 20, 12, 0)));
    }

    @Test
    @DisplayName("空输入或无法识别返回 null")
    void resolveBlankOrUnknownReturnsNull() {
        assertNull(resolver.resolve(null, BASE));
        assertNull(resolver.resolve("  ", BASE));
        assertNull(resolver.resolve("尽快", BASE));
    }

    @Test
    @DisplayName("超大天数不溢出")
    void resolveLargeDaysAfter() {
        assertEquals(LocalDateTime.of(2027, 2, 21, 18, 0), resolver.resolve("99天后", BASE));
    }

    @Test
    @DisplayName("中文二十天按 20 天计算")
    void resolveChineseTwentyDays() {
        assertEquals(LocalDateTime.of(2026, 12, 4, 18, 0), resolver.resolve("二十天后", BASE));
    }

    @Test
    @DisplayName("粤语口语时间表达能正确换算")
    void resolveCantoneseDates() {
        // BASE = 2026-11-14 (Saturday)
        assertEquals(LocalDateTime.of(2026, 11, 15, 18, 0), resolver.resolve("听日", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 16, 18, 0), resolver.resolve("后日", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 17, 18, 0), resolver.resolve("下礼拜二之前", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 20, 18, 0), resolver.resolve("今个礼拜五下班之前", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 17, 18, 0), resolver.resolve("下個禮拜二", BASE));
    }

    @Test
    @DisplayName("英文相对日期与绝对日期能正确换算")
    void resolveEnglishDates() {
        assertEquals(LocalDateTime.of(2026, 11, 14, 18, 0), resolver.resolve("by EOD today", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 15, 18, 0), resolver.resolve("tomorrow", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 17, 18, 0), resolver.resolve("in 3 days", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 16, 18, 0), resolver.resolve("next Monday", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 20, 18, 0), resolver.resolve("by Friday", BASE));
        assertEquals(LocalDateTime.of(2026, 11, 30, 18, 0), resolver.resolve("end of the month", BASE));
        assertEquals(LocalDateTime.of(2026, 12, 18, 18, 0), resolver.resolve("Dec 18th", BASE));
        assertEquals(LocalDateTime.of(2026, 12, 18, 18, 0), resolver.resolve("2026-12-18", BASE));
    }
}
