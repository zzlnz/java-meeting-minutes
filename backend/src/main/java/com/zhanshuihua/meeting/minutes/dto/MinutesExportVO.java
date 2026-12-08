package com.zhanshuihua.meeting.minutes.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 导出专用结构：把纪要实体、会议表头和待办聚合成一个纯 POJO。
 *
 * 渲染器只认这个对象、不碰数据库，所以 Word/PDF 两种输出可以用同一份数据、
 * 各自的渲染器都能脱离 Spring 单独测试。
 */
@Data
public class MinutesExportVO {

    private String title;
    /** 会议类型的中文名，例如「评审会」 */
    private String templateLabel;
    private String deptName;
    private String organizerName;
    private String participantNames;
    private String startTime;
    private String location;
    private String source;
    private String confirmStatus;
    private String summary;

    private List<TopicItem> topics = new ArrayList<>();
    private List<DecisionItem> decisions = new ArrayList<>();
    private List<TodoItem> todos = new ArrayList<>();
    /** 未处理到的片段说明，没有缺口时为空 */
    private List<String> gaps = new ArrayList<>();

    @Data
    public static class TopicItem {
        private String title;
        private String conclusion;
    }

    @Data
    public static class DecisionItem {
        private String content;
        private String quote;
    }

    @Data
    public static class TodoItem {
        private String content;
        private String assigneeName;
        private String dueTime;
        private String priority;
        /** 草稿/已派发，让阅读者知道这条还没确认 */
        private String dispatchLabel;
        private String quote;
    }
}
