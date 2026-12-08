package com.zhanshuihua.meeting.ai.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("PromptTemplates 高密度浓缩与防误抽约束")
class PromptTemplatesTest {

    @Test
    @DisplayName("extractSystem 包含摘要字数、禁止逐人拆议题、决策与待办边界、逐字 quote 与防凑数约束")
    void extractSystemContainsConciseRules() {
        String prompt = PromptTemplates.extractSystem();
        assertTrue(prompt.contains("100~200 字"));
        assertTrue(prompt.contains("2~5 个宏观主题"));
        assertTrue(prompt.contains("禁止把每位参会人的个人分工各自拆成一条独立议题"));
        assertTrue(prompt.contains("绝不重复写进 decisions"));
        assertTrue(prompt.contains("严禁改写、意译或用省略号"));
        assertTrue(prompt.contains("同一人同一模块的连续子步骤合并为 1 条紧凑待办"));
        assertTrue(prompt.contains("返回空数组 []"));
    }

    @Test
    @DisplayName("mergeSystem 与 mergeFilesSystem 收紧摘要篇幅并要求浓缩归并")
    void mergeSystemsEnforceConciseLimits() {
        String merge = PromptTemplates.mergeSystem();
        assertTrue(merge.contains("200~350 字以内"));
        assertTrue(merge.contains("2~6 条"));
        assertTrue(merge.contains("剔除已体现在 todos 中的个人任务分工"));
        assertTrue(merge.contains("同一人同一模块的碎片子步骤必须合并"));

        String mergeFiles = PromptTemplates.mergeFilesSystem();
        assertTrue(mergeFiles.contains("350 字以内"));
        assertTrue(mergeFiles.contains("2~6 条"));
        assertTrue(mergeFiles.contains("剔除已体现在 todos 中的个人任务分工"));
        assertTrue(mergeFiles.contains("conflicts"));
    }

    @Test
    @DisplayName("summaryExtractSystem 控制三类条数上限与长度边界")
    void summaryExtractSystemEnforcesBounds() {
        String prompt = PromptTemplates.summaryExtractSystem();
        assertTrue(prompt.contains("topics 最多 5 条"));
        assertTrue(prompt.contains("decisions 最多 5 条"));
        assertTrue(prompt.contains("todos 最多 8 条"));
        assertTrue(prompt.contains("常规纪律、口号"));
        assertTrue(prompt.contains("返回空数组 []"));
    }

    @Test
    @DisplayName("templateInstruction 五类会议模板均包含精炼不流水账引导")
    void templateInstructionCoversAllBranches() {
        assertTrue(PromptTemplates.templateInstruction("REVIEW").contains("流水账"));
        assertTrue(PromptTemplates.templateInstruction("WEEKLY").contains("高度浓缩"));
        assertTrue(PromptTemplates.templateInstruction("ONE_ON_ONE").contains("紧凑提炼"));
        assertTrue(PromptTemplates.templateInstruction("RETRO").contains("直击"));
        assertTrue(PromptTemplates.templateInstruction(null).contains("绝不跨模块重复"));
    }
}
