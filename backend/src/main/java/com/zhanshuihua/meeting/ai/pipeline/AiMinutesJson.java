package com.zhanshuihua.meeting.ai.pipeline;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 模型输出的统一结构：抽取单块和归并多块都用它。
 */
@Data
public class AiMinutesJson {

    private String summary;
    private List<Topic> topics = new ArrayList<>();
    private List<Decision> decisions = new ArrayList<>();
    private List<TodoCandidate> todos = new ArrayList<>();

    @Data
    public static class Topic {
        private String title;
        private String conclusion;
    }

    @Data
    public static class Decision {
        private String content;
        private String quote;
    }

    @Data
    public static class TodoCandidate {
        private String content;
        private String assignee;
        private String dueText;
        private String priority;
        private String quote;
    }
}
