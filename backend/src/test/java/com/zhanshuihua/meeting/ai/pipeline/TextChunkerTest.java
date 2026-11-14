package com.zhanshuihua.meeting.ai.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("TextChunker 长文本切块")
class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    @Test
    @DisplayName("空文本返回空列表")
    void blankReturnsEmpty() {
        assertTrue(chunker.split(null, 300, 50).isEmpty());
        assertTrue(chunker.split("   ", 300, 50).isEmpty());
    }

    @Test
    @DisplayName("短文本不切分")
    void shortTextKeepsSingleChunk() {
        List<String> chunks = chunker.split("本次会议讨论登录模块。", 300, 50);

        assertEquals(1, chunks.size());
        assertEquals("本次会议讨论登录模块。", chunks.get(0));
    }

    @Test
    @DisplayName("长文本按句子边界切分且每块不超过上限")
    void longTextSplitsWithinLimit() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 300; i++) {
            sb.append("第").append(i).append("句内容。");
        }
        List<String> chunks = chunker.split(sb.toString(), 300, 50);

        assertTrue(chunks.size() >= 5);
        chunks.forEach((c) -> assertFalse(c.isEmpty()));
        chunks.forEach((c) -> assertTrue(c.length() <= 300));
        assertTrue(chunks.get(chunks.size() - 1).contains("第300句内容"));
    }

    @Test
    @DisplayName("无标点长文本也能完整切分")
    void textWithoutPunctuationIsFullyCovered() {
        String text = "a".repeat(1000);
        List<String> chunks = chunker.split(text, 300, 0);

        assertEquals(1000, String.join("", chunks).length());
        chunks.forEach((c) -> assertTrue(c.length() <= 300));
    }

    @Test
    @DisplayName("长度恰好等于上限时不切分")
    void exactLimitKeepsSingleChunk() {
        String text = "a".repeat(300);

        List<String> chunks = chunker.split(text, 300, 50);

        assertEquals(1, chunks.size());
        assertEquals(300, chunks.get(0).length());
    }

    @Test
    @DisplayName("块大小低于 200 时按下限 200 处理")
    void tinySizeFallsBackToMinimum() {
        List<String> chunks = chunker.split("a".repeat(500), 50, 10);

        assertTrue(chunks.size() >= 3);
        chunks.forEach((c) -> assertTrue(c.length() <= 200));
    }

    @Test
    @DisplayName("重叠超过限制时被收敛")
    void oversizedOverlapIsCapped() {
        List<String> chunks = chunker.split("a".repeat(1000), 300, 9999);

        assertTrue(chunks.size() >= 4);
        chunks.forEach((c) -> assertTrue(c.length() <= 300));
    }
}
