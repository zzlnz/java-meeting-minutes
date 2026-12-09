package com.zhanshuihua.meeting.ai.pipeline;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("MinutesReviewer 质量复核")
class MinutesReviewerTest {

    private static final String TRANSCRIPT =
            "王五说测试用例要在周三前写完，李四负责前端联调，埋点方案下周评审。";

    private MinutesReviewer reviewer;
    private NormalizedMinutes minutes;

    @BeforeEach
    void setUp() {
        reviewer = new MinutesReviewer();
        minutes = new NormalizedMinutes();
        minutes.setSummary("本次会议确定了测试与联调的分工");
        minutes.setTopics(List.of());
        minutes.setDecisions(List.of());
        minutes.setTodos(List.of());
    }

    private TodoDraft todo(String content, String quote, String confidence) {
        TodoDraft draft = new TodoDraft();
        draft.setContent(content);
        draft.setQuote(quote);
        draft.setConfidence(new BigDecimal(confidence));
        draft.setNeedReview(false);
        return draft;
    }

    @Test
    @DisplayName("原文依据能定位时不报问题")
    void 依据可定位时无问题() {
        minutes.setTodos(List.of(todo("写测试用例", "测试用例要在周三前写完", "0.90")));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertTrue(result.clean());
        assertEquals(0, result.unverifiableQuotes());
    }

    @Test
    @DisplayName("原文依据找不到时标记待复核并把置信度封顶到 0.5")
    void 依据找不到时降置信度() {
        TodoDraft draft = todo("采购服务器", "需要采购三台服务器并上架", "0.92");
        minutes.setTodos(List.of(draft));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertEquals(1, result.unverifiableQuotes());
        assertTrue(draft.isNeedReview(), "查不到依据的待办必须标记人工复核");
        assertEquals(0, new BigDecimal("0.50").compareTo(draft.getConfidence()), "置信度应封顶 0.5");
        assertTrue(result.issues().stream().anyMatch(i -> "QUOTE_NOT_FOUND".equals(i.type())));
    }

    @Test
    @DisplayName("置信度本来就低于 0.5 时不再上调")
    void 低置信度不被上调() {
        TodoDraft draft = todo("采购服务器", "需要采购三台服务器并上架", "0.30");
        minutes.setTodos(List.of(draft));

        reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertEquals(0, new BigDecimal("0.30").compareTo(draft.getConfidence()));
    }

    @Test
    @DisplayName("摘要只是复述标题时报出来")
    void 摘要复述标题() {
        minutes.setSummary("研发周会");

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertTrue(result.issues().stream().anyMatch(i -> "SUMMARY_RESTATES_TITLE".equals(i.type())));
    }

    @Test
    @DisplayName("摘要与标题只差标点也算复述")
    void 标点差异仍算复述() {
        minutes.setSummary("研发周会。");

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertTrue(result.issues().stream().anyMatch(i -> "SUMMARY_RESTATES_TITLE".equals(i.type())));
    }

    @Test
    @DisplayName("摘要有实质内容时不误报")
    void 摘要有内容时不误报() {
        minutes.setSummary("会议确定了测试用例和前端联调的负责人与时间");

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertFalse(result.issues().stream().anyMatch(i -> "SUMMARY_RESTATES_TITLE".equals(i.type())));
    }

    @Test
    @DisplayName("没有转写文本时不做依据校验，避免误报")
    void 无转写时不误报() {
        minutes.setTodos(List.of(todo("采购服务器", "需要采购三台服务器并上架", "0.92")));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, null, "研发周会");

        assertEquals(0, result.unverifiableQuotes());
    }

    @Test
    @DisplayName("没有原文依据的待办直接跳过")
    void 无依据的待办跳过() {
        TodoDraft draft = todo("写测试用例", null, "0.90");
        minutes.setTodos(List.of(draft));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertEquals(0, result.unverifiableQuotes());
        assertFalse(draft.isNeedReview());
    }

    @Test
    @DisplayName("短依据也能定位")
    void 短依据可定位() {
        minutes.setTodos(List.of(todo("前端联调", "联调", "0.90")));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertEquals(0, result.unverifiableQuotes());
    }

    @Test
    @DisplayName("决策的原文依据找不到时也报出来")
    void 决策依据找不到() {
        AiMinutesJson.Decision decision = new AiMinutesJson.Decision();
        decision.setContent("下季度扩招");
        decision.setQuote("下季度计划扩招十名工程师");
        minutes.setDecisions(List.of(decision));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertTrue(result.issues().stream().anyMatch(i -> "DECISION_QUOTE_NOT_FOUND".equals(i.type())));
    }

    @Test
    @DisplayName("空待办与空决策不抛异常")
    void 空集合不抛异常() {
        minutes.setTodos(null);
        minutes.setDecisions(null);

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, TRANSCRIPT, "研发周会");

        assertTrue(result.clean());
    }

    @Test
    @DisplayName("英文依据存在大小写、标点或轻微删改时仍可定位不降置信度")
    void 英文依据容错定位() {
        String enTranscript = "Liu Yang, please scan the developer portal for broken links and verify examples before Friday.";
        TodoDraft draft = todo("扫描开发者门户断链并验证示例",
                "Please scan developer portal broken links and verify examples", "0.90");
        minutes.setTodos(List.of(draft));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, enTranscript, "Weekly Sync");

        assertEquals(0, result.unverifiableQuotes());
        assertFalse(draft.isNeedReview());
        assertEquals(0, new BigDecimal("0.90").compareTo(draft.getConfidence()));
    }

    @Test
    @DisplayName("粤语口语依据前部轻微改写时通过中段锚点仍可定位")
    void 粤语依据中段定位() {
        String yueTranscript = "张三，麻烦你喺下礼拜二之前，将定稿模板统一导入客服系统，后台配置上线。";
        TodoDraft draft = todo("导入定稿模板并配置上线",
                "请在礼拜二之前将定稿模板统一导入客服系统后台配置上线", "0.90");
        minutes.setTodos(List.of(draft));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, yueTranscript, "客服沟通会");

        assertEquals(0, result.unverifiableQuotes());
        assertFalse(draft.isNeedReview());
    }

    @Test
    @DisplayName("英文会议中完全编造的原文依据仍被封顶至 0.50")
    void 英文编造依据仍降分() {
        String enTranscript = "Let us review the Q4 release checklist next Monday.";
        TodoDraft draft = todo("升级生产数据库版本",
                "Upgrade production database cluster before December", "0.90");
        minutes.setTodos(List.of(draft));

        MinutesReviewer.ReviewResult result = reviewer.review(minutes, enTranscript, "Release Sync");

        assertEquals(1, result.unverifiableQuotes());
        assertTrue(draft.isNeedReview());
        assertEquals(0, new BigDecimal("0.50").compareTo(draft.getConfidence()));
    }
}
