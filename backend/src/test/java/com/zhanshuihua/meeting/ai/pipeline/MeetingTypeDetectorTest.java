package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.ai.llm.LlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MeetingTypeDetector 证据门控")
class MeetingTypeDetectorTest {

    private static final String REVIEW_TEXT =
            "今天做方案评审，先过一遍上线风险，结论和待确认项列一下。";

    private LlmClient llmClient;
    private MeetingTypeDetector detector;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        detector = new MeetingTypeDetector(llmClient);
    }

    private void modelAnswers(String answer) {
        when(llmClient.chat(anyString(), anyString()))
                .thenReturn(new LlmClient.LlmResponse(answer, 1, 1, 1L));
    }

    @Test
    @DisplayName("通用类型不做门控，也不调模型")
    void 通用类型不门控() {
        MeetingTypeDetector.Detection d = detector.detect("GENERAL", "研发周会", "本周进展顺利");

        assertEquals("GENERAL", d.finalType());
        verify(llmClient, never()).chat(anyString(), anyString());
    }

    @Test
    @DisplayName("没有转写时不做门控")
    void 无转写不门控() {
        MeetingTypeDetector.Detection d = detector.detect("REVIEW", "方案评审", null);

        assertEquals("REVIEW", d.finalType());
        verify(llmClient, never()).chat(anyString(), anyString());
    }

    @Test
    @DisplayName("证据充分且模型确认时保持原类型")
    void 证据充分且确认() {
        modelAnswers("CONFIRM");

        MeetingTypeDetector.Detection d = detector.detect("REVIEW", "方案评审", REVIEW_TEXT);

        assertEquals("REVIEW", d.finalType());
        assertEquals("CONFIRM", d.modelVerdict());
    }

    @Test
    @DisplayName("找不到证据词时直接降级，不调模型")
    void 无证据直接降级() {
        MeetingTypeDetector.Detection d = detector.detect("RETRO", "预算讨论", "这个季度预算要重新算一遍");

        assertEquals("GENERAL", d.finalType());
        assertEquals("NO_EVIDENCE", d.ruleVerdict());
        verify(llmClient, never()).chat(anyString(), anyString());
    }

    @Test
    @DisplayName("规则命中但模型反对时降级为通用")
    void 模型反对时降级() {
        modelAnswers("DOWNGRADE");

        MeetingTypeDetector.Detection d = detector.detect("REVIEW", "方案评审", REVIEW_TEXT);

        assertEquals("GENERAL", d.finalType());
        assertEquals("DOWNGRADE", d.modelVerdict());
    }

    @Test
    @DisplayName("模型调用失败时按规则结果处理")
    void 模型异常时规则生效() {
        when(llmClient.chat(anyString(), anyString())).thenThrow(new RuntimeException("连接失败"));

        MeetingTypeDetector.Detection d = detector.detect("REVIEW", "方案评审", REVIEW_TEXT);

        assertEquals("REVIEW", d.finalType());
        assertEquals("ERROR", d.modelVerdict());
    }

    @Test
    @DisplayName("模型不能把通用会议升级成特定类型")
    void 模型不能升级() {
        modelAnswers("CONFIRM");

        MeetingTypeDetector.Detection d = detector.detect("GENERAL", "复盘会", "复盘改进动作和根因");

        assertEquals("GENERAL", d.finalType());
    }

    @Test
    @DisplayName("非法类型值按通用处理")
    void 非法类型按通用() {
        MeetingTypeDetector.Detection d = detector.detect("随便写的", "周会", "本周进展");

        assertEquals("GENERAL", d.finalType());
    }

    @Test
    @DisplayName("标题命中的权重高于正文")
    void 标题权重更高() {
        int titleHit = detector.evidenceScore("WEEKLY", "周会", "今天聊聊别的事");
        int bodyHit = detector.evidenceScore("WEEKLY", "会议", "周会");

        assertEquals(3, titleHit);
        assertEquals(1, bodyHit);
    }

    @Test
    @DisplayName("模型只被要求回答 CONFIRM 或 DOWNGRADE")
    void 模型提示词限定两种回答() {
        modelAnswers("CONFIRM");

        detector.detect("REVIEW", "方案评审", REVIEW_TEXT);

        org.mockito.ArgumentCaptor<String> systemCaptor =
                org.mockito.ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(systemCaptor.capture(), anyString());
        String system = systemCaptor.getValue();
        org.junit.jupiter.api.Assertions.assertTrue(system.contains("CONFIRM"));
        org.junit.jupiter.api.Assertions.assertTrue(system.contains("DOWNGRADE"));
    }
}
