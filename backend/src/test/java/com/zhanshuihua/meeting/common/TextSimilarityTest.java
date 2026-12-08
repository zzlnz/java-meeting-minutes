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

    @Test
    @DisplayName("带人名前缀与尾部目的从句的同义待办判为重复")
    void prefixNameAndPurposeClauseCollapsed() {
        assertTrue(TextSimilarity.isNearDuplicate(
                "对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。",
                "赵敏统一对接业务部门，收集需求反馈并记录。",
                java.util.List.of("赵敏")));
    }

    @Test
    @DisplayName("传入人名后仍保留真正不同的任务")
    void knownNamesDoNotOverMergeDifferentTasks() {
        assertFalse(TextSimilarity.isNearDuplicate(
                "李四输出客户信息模块后端接口设计文档。",
                "李四完成客户信息模块后端接口开发及自测。",
                java.util.List.of("李四")));
        assertFalse(TextSimilarity.isNearDuplicate(
                "赵敏本周内输出需求规格说明书和用户操作手册初稿，并与业务对齐。",
                "赵敏输出需求规格说明书初稿并与业务对齐。",
                java.util.List.of("赵敏")));
    }

    @Test
    @DisplayName("精简核心完整包含在扩写版本中判为重复")
    void conciseVersionContainedInExpandedVersionIsDuplicate() {
        assertTrue(TextSimilarity.isNearDuplicate(
                "统筹本次办公流程优化全部工作，制定整体优化方案，把控所有任务进度",
                "统筹本次办公流程优化全部工作，制定整体优化方案，把控所有任务进度，定期汇总工作完成情况，协调解决全员工作对接中的各类问题。",
                java.util.List.of("张三")));
        assertTrue(TextSimilarity.isNearDuplicate(
                "张三梳理团队日常办公对接流程，制定标准化办公对接制度，确保全员遵守",
                "梳理团队日常办公对接流程，制定标准化办公对接制度，明确工作汇报、任务交接、跨人协作的统一规范，落地执行并监督全员遵守。",
                java.util.List.of("张三")));
    }

    @Test
    @DisplayName("仅有较短公共前缀的不同任务不误判为重复")
    void shortSharedPrefixDifferentTasksNotDuplicate() {
        assertFalse(TextSimilarity.isNearDuplicate(
                "完成客户模块接口文档编写",
                "完成客户模块接口联调测试",
                java.util.List.of("李四")));
    }
}