package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.service.AiTraceService;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

@DisplayName("MinutesPipeline 跨文件归并去重")
class MinutesPipelineTest {

    private MinutesPipeline pipeline;

    @BeforeEach
    void setUp() {
        pipeline = new MinutesPipeline(mock(LlmClient.class), new AiProperties(),
                new TextChunker(), mock(AssigneeResolver.class), mock(DateResolver.class),
                new TodoDeduper(), mock(AiTraceService.class));
    }

    @Test
    @DisplayName("同一决定的不同说法合并为一条并合并来源")
    void mergesSemanticallySameDecisions() {
        AiMinutesJson json = baseJson();
        json.getDecisions().add(decision("统一使用 JWT 做登录鉴权", "a.txt"));
        json.getDecisions().add(decision("统一使用 JWT 作为鉴权方案", "b.txt"));

        NormalizedMinutes result = pipeline.normalize(json, new Meeting(), List.of(), "文本");

        assertEquals(1, result.getDecisions().size());
        assertEquals(List.of("a.txt", "b.txt"), result.getDecisions().get(0).getSourceFiles());
    }

    @Test
    @DisplayName("技术方案不同时保留两条决策")
    void keepsDifferentDecisions() {
        AiMinutesJson json = baseJson();
        json.getDecisions().add(decision("统一使用 JWT 做登录鉴权", "a.txt"));
        json.getDecisions().add(decision("统一使用 OAuth 做登录鉴权", "b.txt"));

        NormalizedMinutes result = pipeline.normalize(json, new Meeting(), List.of(), "文本");

        assertEquals(2, result.getDecisions().size());
    }

    @Test
    @DisplayName("近义议题标题自动合并并保留更完整结论与来源并集")
    void mergesNearDuplicateTopics() {
        AiMinutesJson json = baseJson();
        json.getTopics().add(topic("项目开发分工与交付节点安排", "前后端分头推进", "a.txt"));
        json.getTopics().add(topic("项目开发分工及交付节点安排", "前端本周完成联调，后端下周一压测上线", "b.txt"));
        json.getTopics().add(topic("线上告警与值班规范", "核心接口异常 15 分钟内响应", "b.txt"));

        NormalizedMinutes result = pipeline.normalize(json, new Meeting(), List.of(), "文本");

        assertEquals(2, result.getTopics().size());
        assertEquals("前端本周完成联调，后端下周一压测上线", result.getTopics().get(0).getConclusion());
        assertEquals(List.of("a.txt", "b.txt"), result.getTopics().get(0).getSourceFiles());
    }

    private AiMinutesJson baseJson() {
        AiMinutesJson json = new AiMinutesJson();
        json.setSummary("会议摘要");
        json.setTopics(new ArrayList<>());
        json.setDecisions(new ArrayList<>());
        json.setTodos(new ArrayList<>());
        json.setConflicts(new ArrayList<>());
        return json;
    }

    private AiMinutesJson.Topic topic(String title, String conclusion, String source) {
        AiMinutesJson.Topic topic = new AiMinutesJson.Topic();
        topic.setTitle(title);
        topic.setConclusion(conclusion);
        topic.setSourceFiles(new ArrayList<>(List.of(source)));
        return topic;
    }

    private AiMinutesJson.Decision decision(String content, String source) {
        AiMinutesJson.Decision decision = new AiMinutesJson.Decision();
        decision.setContent(content);
        decision.setSourceFiles(new ArrayList<>(List.of(source)));
        return decision;
    }
}
