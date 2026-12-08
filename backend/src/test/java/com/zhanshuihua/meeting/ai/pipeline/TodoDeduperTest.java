package com.zhanshuihua.meeting.ai.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("待办近似去重")
class TodoDeduperTest {

    private final TodoDeduper deduper = new TodoDeduper();

    @Test
    @DisplayName("一字之差的重复只保留一条")
    void nearDuplicateCollapsedToOne() {
        List<TodoDraft> result = deduper.dedupe(List.of(
                draft("对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。"),
                draft("对接业务部门收集需求反馈，统一确认和记录，避免信息不对齐。")));

        assertEquals(1, result.size());
    }

    @Test
    @DisplayName("近似重复保留信息更完整的那条")
    void keepsMoreCompleteContent() {
        List<TodoDraft> result = deduper.dedupe(List.of(
                draft("张三负责项目整体进度管控和跨部门协调，对接业务需求变更。"),
                draft("张三负责项目整体进度管控、跨部门协调，对接业务需求变更，避免信息混乱。")));

        assertEquals(1, result.size());
        assertEquals("张三负责项目整体进度管控、跨部门协调，对接业务需求变更，避免信息混乱。",
                result.get(0).getContent());
    }

    @Test
    @DisplayName("同一人的不同任务全部保留")
    void differentTasksAllKept() {
        List<TodoDraft> result = deduper.dedupe(List.of(
                draft("李四输出客户信息模块后端接口设计文档。"),
                draft("李四完成客户信息模块后端接口开发及自测。")));

        assertEquals(2, result.size());
    }

    @Test
    @DisplayName("各自含有对方没有的信息时不合并")
    void partiallyOverlappingTasksBothKept() {
        List<TodoDraft> result = deduper.dedupe(List.of(
                draft("赵敏本周内输出需求规格说明书和用户操作手册初稿，并与业务对齐。"),
                draft("赵敏输出需求规格说明书初稿并与业务对齐。")));

        assertEquals(2, result.size());
    }

    @Test
    @DisplayName("空内容被丢弃")
    void blankContentDropped() {
        List<TodoDraft> result = deduper.dedupe(List.of(draft(""), draft("完成接口文档")));

        assertEquals(1, result.size());
        assertEquals("完成接口文档", result.get(0).getContent());
    }

    @Test
    @DisplayName("人名前缀与目的从句同义待办合并并互补保留负责人和截止时间")
    void mergesPrefixDuplicateAndPreservesFields() {
        TodoDraft withoutAssignee = draft("对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。");
        withoutAssignee.setPriority("NORMAL");

        TodoDraft withAssignee = draft("赵敏统一对接业务部门，收集需求反馈并记录。");
        withAssignee.setAssigneeId(5L);
        withAssignee.setAssigneeName("赵敏");
        java.time.LocalDateTime due = java.time.LocalDateTime.of(2026, 12, 11, 18, 0);
        withAssignee.setDueTime(due);
        withAssignee.setPriority("HIGH");

        List<TodoDraft> result = deduper.dedupe(List.of(withoutAssignee, withAssignee), List.of("赵敏"));

        assertEquals(1, result.size());
        assertEquals("对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。", result.get(0).getContent());
        assertEquals(5L, result.get(0).getAssigneeId());
        assertEquals("赵敏", result.get(0).getAssigneeName());
        assertEquals(due, result.get(0).getDueTime());
        assertEquals("HIGH", result.get(0).getPriority());
    }

    private TodoDraft draft(String content) {
        TodoDraft draft = new TodoDraft();
        draft.setContent(content);
        return draft;
    }
}