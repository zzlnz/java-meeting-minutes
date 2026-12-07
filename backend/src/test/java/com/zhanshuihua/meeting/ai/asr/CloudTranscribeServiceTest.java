package com.zhanshuihua.meeting.ai.asr;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 只测不依赖网络的纯逻辑：热词解析、分句提取、时间戳换算。
 */
class CloudTranscribeServiceTest {

    @Test
    void 热词按多种分隔符解析并统一权重() {
        Map<String, Integer> vocabulary = CloudTranscribeService.parseHotwords("王五，赵敏、埋点;联调 测试用例");

        assertEquals(5, vocabulary.size());
        assertEquals(4, vocabulary.get("王五"));
        assertEquals(4, vocabulary.get("测试用例"));
    }

    @Test
    void 空热词不产生参数() {
        assertTrue(CloudTranscribeService.parseHotwords(null).isEmpty());
        assertTrue(CloudTranscribeService.parseHotwords("   ").isEmpty());
    }

    @Test
    void 开启说话人分离时取全部分句() {
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("text", "第一句");
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("text", "第二句");
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("sentences", List.of(first, second));
        output.put("sentence", second);

        assertEquals(2, CloudTranscribeService.extractSentences(output).size());
    }

    @Test
    void 未开说话人分离时退回单句() {
        Map<String, Object> sentence = new LinkedHashMap<>();
        sentence.put("text", "只有一句");
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("sentence", sentence);

        List<Map<String, Object>> sentences = CloudTranscribeService.extractSentences(output);

        assertEquals(1, sentences.size());
        assertEquals("只有一句", sentences.get(0).get("text"));
    }

    @Test
    void 没有分句字段时返回空列表() {
        assertTrue(CloudTranscribeService.extractSentences(new LinkedHashMap<>()).isEmpty());
    }

    @Test
    void 毫秒转秒并叠加分段偏移() {
        Map<String, Object> sentence = new LinkedHashMap<>();
        sentence.put("begin_time", 760);
        sentence.put("end_time", 3800);
        sentence.put("text", "这里是第二段的句子");

        // 第二段起点 270 秒
        Map<String, Object> segment = CloudTranscribeService.toSegment(sentence, 270_000L);

        assertEquals(270.76, (double) segment.get("start"), 0.0001);
        assertEquals(273.8, (double) segment.get("end"), 0.0001);
        assertEquals("这里是第二段的句子", segment.get("text"));
    }

    @Test
    void 缺失时间戳按零处理而不是抛异常() {
        Map<String, Object> sentence = new LinkedHashMap<>();
        sentence.put("text", "没有时间戳");

        Map<String, Object> segment = CloudTranscribeService.toSegment(sentence, 0L);

        assertEquals(0.0, (double) segment.get("start"), 0.0001);
        assertEquals(0.0, (double) segment.get("end"), 0.0001);
    }
}