package com.zhanshuihua.meeting.minutes.dto;

import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 从摘要中识别出的结构化内容，不包含 summary/todos。
 */
@Data
public class MinutesExtractResult {

    private List<AiMinutesJson.Topic> topics = new ArrayList<>();

    private List<AiMinutesJson.Decision> decisions = new ArrayList<>();

    private List<MinutesExtractTodo> todos = new ArrayList<>();
}
