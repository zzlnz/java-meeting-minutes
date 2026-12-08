package com.zhanshuihua.meeting.minutes.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.dto.ChunkGap;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.dto.MeetingVO;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.entity.TodoItem;
import com.zhanshuihua.meeting.todo.mapper.TodoItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 组装导出数据：纪要实体 + 会议表头 + 待办，交给渲染器。
 *
 * 待办直接按 minutes_id 查 mapper，不走 TodoService.page —— 后者对非管理员
 * 强制加「与我相关」的过滤，导出会被漏数据。
 */
@Service
@RequiredArgsConstructor
public class MinutesExportService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 与前端 app.js 的 MEETING_TEMPLATES 对应 */
    private static final Map<String, String> TEMPLATE_LABELS = Map.of(
            "GENERAL", "通用会议",
            "REVIEW", "评审会",
            "WEEKLY", "周会",
            "ONE_ON_ONE", "一对一",
            "RETRO", "复盘会");

    private final MeetingMinutesMapper minutesMapper;
    private final MeetingService meetingService;
    private final TodoItemMapper todoMapper;
    private final SysUserMapper userMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MinutesExportVO build(Long minutesId) {
        MeetingMinutes minutes = minutesMapper.selectById(minutesId);
        if (minutes == null) {
            throw new BizException(404, "纪要不存在");
        }
        MeetingVO meeting = meetingService.detail(minutes.getMeetingId());

        MinutesExportVO vo = new MinutesExportVO();
        vo.setTitle(meeting.getTitle());
        vo.setTemplateLabel(TEMPLATE_LABELS.getOrDefault(
                normalize(meeting.getTemplateType()), "通用会议"));
        vo.setDeptName(meeting.getDeptName());
        vo.setOrganizerName(meeting.getOrganizerName());
        vo.setParticipantNames(meeting.getParticipantNames() == null ? null
                : String.join("、", meeting.getParticipantNames()));
        vo.setStartTime(meeting.getStartTime() == null ? null : meeting.getStartTime().format(TIME));
        vo.setLocation(meeting.getLocation());
        vo.setSource("AI".equals(minutes.getSource()) ? "AI 生成" : "人工录入");
        vo.setConfirmStatus("PUBLISHED".equals(minutes.getConfirmStatus()) ? "已发布" : "草稿待确认");
        vo.setSummary(minutes.getSummary());

        vo.setTopics(readList(minutes.getTopics(), AiMinutesJson.Topic.class).stream()
                .map(t -> {
                    MinutesExportVO.TopicItem item = new MinutesExportVO.TopicItem();
                    item.setTitle(t.getTitle());
                    item.setConclusion(t.getConclusion());
                    return item;
                }).toList());

        vo.setDecisions(readList(minutes.getDecisions(), AiMinutesJson.Decision.class).stream()
                .map(d -> {
                    MinutesExportVO.DecisionItem item = new MinutesExportVO.DecisionItem();
                    item.setContent(d.getContent());
                    item.setQuote(d.getQuote());
                    return item;
                }).toList());

        vo.setTodos(buildTodos(minutes.getId()));
        vo.setGaps(readList(minutes.getGaps(), ChunkGap.class).stream()
                .map(g -> "第 " + g.chunkIndex() + "/" + g.total() + " 段抽取失败：" + g.errorMsg())
                .toList());
        return vo;
    }

    private List<MinutesExportVO.TodoItem> buildTodos(Long minutesId) {
        List<TodoItem> todos = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getMinutesId, minutesId)
                .orderByAsc(TodoItem::getId));
        if (todos.isEmpty()) {
            return List.of();
        }

        Set<Long> assigneeIds = todos.stream()
                .map(TodoItem::getAssigneeId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> names = assigneeIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(assigneeIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getName, (a, b) -> a));

        List<MinutesExportVO.TodoItem> items = new ArrayList<>();
        for (TodoItem todo : todos) {
            MinutesExportVO.TodoItem item = new MinutesExportVO.TodoItem();
            item.setContent(todo.getContent());
            item.setAssigneeName(todo.getAssigneeId() == null ? "待指派" : names.get(todo.getAssigneeId()));
            item.setDueTime(todo.getDueTime() == null ? null : todo.getDueTime().format(TIME));
            item.setPriority(todo.getPriority());
            item.setQuote(todo.getSourceQuote());
            item.setDispatchLabel("DISPATCHED".equals(todo.getDispatchStatus()) ? "已派发" : "草稿待确认");
            items.add(item);
        }
        return items;
    }

    /** 老数据的 JSON 列可能字段缺失或结构不对，解析失败时退化为空列表，不让导出整体失败 */
    private <T> List<T> readList(String json, Class<T> type) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, type));
        } catch (Exception e) {
            return List.of();
        }
    }

    private String normalize(String type) {
        return type == null || type.isBlank() ? "GENERAL" : type.trim().toUpperCase();
    }
}
