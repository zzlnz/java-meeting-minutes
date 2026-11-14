package com.zhanshuihua.meeting.ai.pipeline;

import lombok.Data;

import java.util.List;

@Data
public class NormalizedMinutes {

    private String summary;
    private List<AiMinutesJson.Topic> topics;
    private List<AiMinutesJson.Decision> decisions;
    private List<TodoDraft> todos;
    private List<AiMinutesJson.Conflict> conflicts;
}
