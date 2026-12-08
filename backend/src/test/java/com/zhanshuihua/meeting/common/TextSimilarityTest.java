package com.zhanshuihua.meeting.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("文本近似重复判定")
class TextSimilarityTest {

    @Test
    @DisplayName("只差句末标点判为重复")
    void punctuationOnlyDifferenceIsDuplicate() {
        assertTrue(TextSimilarity.isNearDuplicate(
                "按时完成本职优化工作", "按时完成本职优化工作。"));
    }

    @Test
    @DisplayName("一字之差判为重复")
    void singleCharacterDifferenceIsDuplicate() {
        assertTrue(TextSimilarity.isNearDuplicate(
                "对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。",
                "对接业务部门收集需求反馈，统一确认和记录，避免信息不对齐。"));
    }

    @Test
    @DisplayName("同一人的不同任务不判为重复")
    void differentTasksOfSameAssigneeAreNotDuplicate() {
        assertFalse(TextSimilarity.isNearDuplicate(
                "李四输出客户信息模块后端接口设计文档。",
                "李四完成客户信息模块后端接口开发及自测。"));
    }

    @Test
    @DisplayName("一条包含另一条没有的信息时不判为重复")
    void partiallyOverlappingTasksAreNotDuplicate() {
        assertFalse(TextSimilarity.isNearDuplicate(
                "赵敏本周内输出需求规格说明书和用户操作手册初稿，并与业务对齐。",
                "赵敏输出需求规格说明书初稿并与业务对齐。"));
    }

    @Test
    @DisplayName("空内容不判为重复")
    void blankContentIsNotDuplicate() {
        assertFalse(TextSimilarity.isNearDuplicate(null, "完成接口文档"));
        assertFalse(TextSimilarity.isNearDuplicate("", ""));
    }
}