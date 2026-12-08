package com.zhanshuihua.meeting.minutes.service;

import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.DateResolver;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.dto.MinutesExtractResult;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("MinutesSummaryAiService 摘要抽取去重")
class MinutesSummaryAiServiceTest {

    private LlmClient llmClient;
    private MeetingService meetingService;
    private SysUserMapper userMapper;
    private MinutesSummaryAiService service;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        meetingService = mock(MeetingService.class);
        userMapper = mock(SysUserMapper.class);
        service = new MinutesSummaryAiService(llmClient, meetingService, new DateResolver(), userMapper);
    }

    @Test
    @DisplayName("摘要抽取的近似重复待办合并为一条并互补保留负责人和截止时间")
    void extractDeduplicatesNearDuplicateTodos() {
        Meeting meeting = new Meeting();
        meeting.setId(1L);
        meeting.setOrganizerId(1L);
        meeting.setStartTime(LocalDateTime.of(2026, 12, 8, 14, 0));
        when(meetingService.getMeeting(1L)).thenReturn(meeting);

        SysUser chen = user(1L, "陈志强");
        SysUser zhaomin = user(5L, "赵敏");
        when(userMapper.selectById(1L)).thenReturn(chen);
        when(meetingService.participantUsers(1L)).thenReturn(List.of(zhaomin));

        AiMinutesJson raw = new AiMinutesJson();
        raw.setTopics(List.of());
        raw.setDecisions(List.of());

        AiMinutesJson.TodoCandidate c1 = candidate(
                "对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。", "", "", "NORMAL");
        AiMinutesJson.TodoCandidate c2 = candidate(
                "赵敏统一对接业务部门，收集需求反馈并记录。", "赵敏", "本周五", "HIGH");
        AiMinutesJson.TodoCandidate c3 = candidate(
                "李四输出接口设计文档", "", "", "NORMAL");
        raw.setTodos(List.of(c1, c2, c3));

        when(llmClient.chatJson(anyString(), anyString(), eq(AiMinutesJson.class))).thenReturn(raw);

        MinutesExtractResult result = service.extract(1L, "本次会议明确由赵敏对接业务部门收集需求反馈并本周五前确认。");

        assertEquals(2, result.getTodos().size());
        assertEquals("对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。", result.getTodos().get(0).getContent());
        assertEquals(5L, result.getTodos().get(0).getAssigneeId());
        assertEquals("赵敏", result.getTodos().get(0).getAssigneeName());
        assertNotNull(result.getTodos().get(0).getDueTime());
        assertEquals("HIGH", result.getTodos().get(0).getPriority());
    }

    private SysUser user(Long id, String name) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setName(name);
        return user;
    }

    private AiMinutesJson.TodoCandidate candidate(String content, String assignee, String dueText, String priority) {
        AiMinutesJson.TodoCandidate candidate = new AiMinutesJson.TodoCandidate();
        candidate.setContent(content);
        candidate.setAssignee(assignee);
        candidate.setDueText(dueText);
        candidate.setPriority(priority);
        return candidate;
    }
}
