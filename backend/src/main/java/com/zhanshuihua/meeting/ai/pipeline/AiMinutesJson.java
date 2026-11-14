package com.zhanshuihua.meeting.ai.pipeline;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 模型输出的统一结构：抽取单块、归并多块、跨文件归并都用它。
 */
@Data
public class AiMinutesJson {

    private String summary;
    private List<Topic> topics = new ArrayList<>();
    private List<Decision> decisions = new ArrayList<>();
    private List<TodoCandidate> todos = new ArrayList<>();
    private List<Conflict> conflicts = new ArrayList<>();

    @Data
    public static class Topic {
        private String title;
        private String conclusion;
        /** 来源文件名，批量生成时由后端补齐，模型可不输出 */
        private List<String> sourceFiles = new ArrayList<>();
    }

    @Data
    public static class Decision {
        private String content;
        private String quote;
        private List<String> sourceFiles = new ArrayList<>();
    }

    @Data
    public static class TodoCandidate {
        private String content;
        private String assignee;
        private String dueText;
        private String priority;
        private String quote;
        private String sourceFile;
    }

    /** 跨文件冲突：同一事项在不同文件中说法不一致，不自动裁决 */
    @Data
    public static class Conflict {
        private String topic;
        private String statementA;
        private String sourceA;
        private String statementB;
        private String sourceB;
    }
}
