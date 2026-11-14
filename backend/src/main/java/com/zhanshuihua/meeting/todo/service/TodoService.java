package com.zhanshuihua.meeting.todo.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.dto.TodoDispatchForm;
import com.zhanshuihua.meeting.todo.dto.TodoForm;
import com.zhanshuihua.meeting.todo.dto.TodoVO;
import com.zhanshuihua.meeting.todo.entity.TodoItem;
import com.zhanshuihua.meeting.todo.mapper.TodoItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TodoService {

    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "PENDING", Set.of("ACCEPTED", "CANCELLED"),
            "ACCEPTED", Set.of("DOING", "CANCELLED"),
            "DOING", Set.of("DONE", "CANCELLED"),
            "OVERDUE", Set.of("DOING", "DONE", "CANCELLED"),
            "DONE", Set.of(),
            "CANCELLED", Set.of()
    );

    private final TodoItemMapper todoMapper;
    private final MeetingMapper meetingMapper;
    private final SysUserMapper userMapper;
    private final NotifyService notifyService;
    private final AuditService auditService;

    public PageResult<TodoVO> page(long page, long size, Long assigneeId, String status,
                                   String dispatchStatus, Long meetingId, Long creatorId, String keyword,
                                   Long viewerId) {
        var qw = Wrappers.<TodoItem>lambdaQuery();
        if (viewerId != null) {
            SysUser viewer = userMapper.selectById(viewerId);
            if (viewer == null) {
                throw new BizException(401, "操作人不存在");
            }
            boolean manager = "ADMIN".equals(viewer.getRole()) || "MANAGER".equals(viewer.getRole());
            if (!manager) {
                // 普通员工只能看到与自己相关的待办：负责人、创建人或派发人
                qw.and(w -> w.eq(TodoItem::getAssigneeId, viewerId)
                        .or().eq(TodoItem::getCreatorId, viewerId)
                        .or().eq(TodoItem::getDispatcherId, viewerId));
            }
        }
        if (assigneeId != null) {
            qw.eq(TodoItem::getAssigneeId, assigneeId);
        }
        if (StringUtils.hasText(status)) {
            qw.eq(TodoItem::getStatus, status.trim());
        }
        if (StringUtils.hasText(dispatchStatus)) {
            qw.eq(TodoItem::getDispatchStatus, dispatchStatus.trim());
            if ("DRAFT".equals(dispatchStatus.trim())) {
                qw.ne(TodoItem::getStatus, "CANCELLED");
            }
        }
        if (meetingId != null) {
            qw.eq(TodoItem::getMeetingId, meetingId);
        }
        if (creatorId != null) {
            qw.eq(TodoItem::getCreatorId, creatorId);
        }
        if (StringUtils.hasText(keyword)) {
            qw.like(TodoItem::getContent, keyword.trim());
        }
        qw.orderByDesc(TodoItem::getId);

        Page<TodoItem> p = todoMapper.selectPage(new Page<>(page, size), qw);
        return PageResult.of(p.getTotal(), p.getCurrent(), p.getSize(), toVOList(p.getRecords()));
    }

    public TodoVO detail(Long id) {
        return toVOList(List.of(get(id))).get(0);
    }

    /**
     * 待办中心页签计数：待确认 / 待我接收 / 我负责进行中 / 已完成 / 已逾期 / 全部。
     */
    public Map<String, Long> summary(Long userId) {
        SysUser user = userId == null ? null : userMapper.selectById(userId);
        boolean manager = user != null
                && ("ADMIN".equals(user.getRole()) || "MANAGER".equals(user.getRole()));

        var draftQw = Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getDispatchStatus, "DRAFT")
                .ne(TodoItem::getStatus, "CANCELLED");
        if (!manager) {
            draftQw.eq(TodoItem::getCreatorId, userId);
        }
        long draftMine = userId == null ? 0 : todoMapper.selectCount(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getCreatorId, userId)
                .eq(TodoItem::getDispatchStatus, "DRAFT")
                .ne(TodoItem::getStatus, "CANCELLED"));
        long draft = todoMapper.selectCount(draftQw);
        long pending = todoMapper.selectCount(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getAssigneeId, userId)
                .eq(TodoItem::getDispatchStatus, "DISPATCHED")
                .eq(TodoItem::getStatus, "PENDING"));
        long doing = todoMapper.selectCount(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getAssigneeId, userId)
                .in(TodoItem::getStatus, "ACCEPTED", "DOING"));
        long done = todoMapper.selectCount(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getAssigneeId, userId)
                .eq(TodoItem::getStatus, "DONE"));
        long overdue = todoMapper.selectCount(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getAssigneeId, userId)
                .eq(TodoItem::getStatus, "OVERDUE"));
        long total = todoMapper.selectCount(Wrappers.<TodoItem>lambdaQuery());

        Map<String, Long> result = new LinkedHashMap<>();
        result.put("draft", draft);
        result.put("draftMine", draftMine);
        result.put("pending", pending);
        result.put("doing", doing);
        result.put("done", done);
        result.put("overdue", overdue);
        result.put("total", total);
        return result;
    }

    public TodoItem get(Long id) {
        TodoItem t = todoMapper.selectById(id);
        if (t == null) {
            throw new BizException(404, "待办不存在");
        }
        return t;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(TodoForm form, Long creatorId) {
        TodoItem t = new TodoItem();
        t.setMeetingId(form.getMeetingId());
        t.setMinutesId(form.getMinutesId());
        t.setAssigneeId(form.getAssigneeId());
        t.setCreatorId(creatorId == null ? 1L : creatorId);
        t.setContent(form.getContent().trim());
        t.setDetail(form.getDetail());
        t.setDueTime(form.getDueTime());
        t.setPriority(normalizePriority(form.getPriority()));
        t.setStatus("PENDING");
        t.setSource(StringUtils.hasText(form.getSource()) ? form.getSource() : "MANUAL");
        t.setConfidence(form.getConfidence());
        t.setSourceQuote(form.getSourceQuote());
        t.setNeedReview(form.getNeedReview() == null ? 0 : form.getNeedReview());
        t.setDispatchStatus("DRAFT");
        todoMapper.insert(t);

        auditService.record(t.getCreatorId(), "TODO", "CREATE", t.getId(), t.getContent());

        if (Boolean.TRUE.equals(form.getDispatchNow())) {
            if (form.getAssigneeId() == null) {
                throw new BizException("直接派发必须指定负责人");
            }
            TodoDispatchForm df = new TodoDispatchForm();
            df.setAssigneeId(form.getAssigneeId());
            df.setDueTime(form.getDueTime());
            dispatchInternal(t, df, creatorId);
        }
        return t.getId();
    }

    public void update(Long id, TodoForm form, Long operatorId) {
        TodoItem t = get(id);
        checkManagePermission(t, operatorId);
        if ("DONE".equals(t.getStatus())) {
            throw new BizException("已完成的待办不能修改");
        }
        if (StringUtils.hasText(form.getContent())) {
            t.setContent(form.getContent().trim());
        }
        if (form.getDetail() != null) {
            t.setDetail(form.getDetail());
        }
        if (form.getDueTime() != null) {
            t.setDueTime(form.getDueTime());
        }
        if (StringUtils.hasText(form.getPriority())) {
            t.setPriority(normalizePriority(form.getPriority()));
        }
        if (form.getAssigneeId() != null) {
            t.setAssigneeId(form.getAssigneeId());
        }
        todoMapper.updateById(t);
    }

    public void delete(Long id, Long operatorId) {
        TodoItem t = get(id);
        checkManagePermission(t, operatorId);
        if (!"CANCELLED".equals(t.getStatus()) && !"PENDING".equals(t.getStatus())) {
            throw new BizException("只有待接收或已取消的待办可以删除");
        }
        todoMapper.deleteById(id);
    }

    /**
     * 派发：改待办 + 发通知 + 写审计，必须在同一个事务里。
     */
    @Transactional(rollbackFor = Exception.class)
    public void dispatch(Long id, TodoDispatchForm form, Long operatorId) {
        TodoItem t = get(id);
        if (!"DRAFT".equals(t.getDispatchStatus())) {
            throw new BizException(409, "该待办已派发，如需换人请使用“改派”");
        }
        if (!"PENDING".equals(t.getStatus()) && !"OVERDUE".equals(t.getStatus())) {
            throw new BizException(409, "当前状态不可派发：" + t.getStatus());
        }
        checkConfirmPermission(t, operatorId);
        dispatchInternal(t, form, operatorId);
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchDispatch(List<TodoDispatchForm> forms, Long operatorId) {
        if (forms == null || forms.isEmpty()) {
            throw new BizException("派发列表为空");
        }
        int count = 0;
        for (TodoDispatchForm form : forms) {
            if (form.getId() == null) {
                continue;
            }
            TodoItem t = get(form.getId());
            if (!"DRAFT".equals(t.getDispatchStatus())) {
                throw new BizException(409, "待办 " + t.getId() + " 已派发，不能重复派发");
            }
            if (!"PENDING".equals(t.getStatus()) && !"OVERDUE".equals(t.getStatus())) {
                throw new BizException(409, "待办 " + t.getId() + " 当前状态不可派发");
            }
            checkConfirmPermission(t, operatorId);
            dispatchInternal(t, form, operatorId);
            count++;
        }
        return count;
    }

    /**
     * 改派：已派发的任务换负责人，新负责人收到 TODO_ASSIGNED，旧负责人收到 TODO_REASSIGNED。
     * 已接单/已逾期但未完成的任务也可以改派，改派后回到“待接收”。
     */
    @Transactional(rollbackFor = Exception.class)
    public void reassign(Long id, TodoDispatchForm form, Long operatorId) {
        TodoItem t = get(id);
        if (!"DISPATCHED".equals(t.getDispatchStatus())) {
            throw new BizException(409, "该待办尚未派发，请使用“确认派发”");
        }
        if ("DONE".equals(t.getStatus()) || "CANCELLED".equals(t.getStatus())) {
            throw new BizException(409, "已完成或已取消的待办不能改派");
        }
        if (form.getAssigneeId() == null) {
            throw new BizException("必须指定新的负责人");
        }
        checkManagePermission(t, operatorId);
        Long oldAssignee = t.getAssigneeId();
        t.setAssigneeId(form.getAssigneeId());
        if (form.getDueTime() != null) {
            t.setDueTime(form.getDueTime());
        }
        t.setStatus("PENDING");
        t.setDispatchedAt(LocalDateTime.now());
        t.setDispatcherId(operatorId);
        todoMapper.updateById(t);

        notifyService.send(t.getAssigneeId(), "TODO_ASSIGNED",
                "新待办：" + t.getContent(),
                "截止时间：" + (t.getDueTime() == null ? "待定" : t.getDueTime()),
                "TODO", t.getId());
        if (oldAssignee != null && !oldAssignee.equals(t.getAssigneeId())) {
            notifyService.send(oldAssignee, "TODO_REASSIGNED",
                    "任务已改派：" + t.getContent(), "该任务已由他人负责", "TODO", t.getId());
        }
        auditService.record(operatorId, "TODO", "REASSIGN", t.getId(),
                "改派给用户 " + t.getAssigneeId());
    }

    private void checkConfirmPermission(TodoItem t, Long operatorId) {
        SysUser op = operatorId == null ? null : userMapper.selectById(operatorId);
        if (op == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(op.getRole());
        if (!admin && !Objects.equals(t.getCreatorId(), operatorId)) {
            throw new BizException(403, "只有会议组织者或管理员可以确认派发");
        }
    }

    private void checkManagePermission(TodoItem t, Long operatorId) {
        SysUser op = operatorId == null ? null : userMapper.selectById(operatorId);
        if (op == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(op.getRole());
        boolean owner = Objects.equals(t.getCreatorId(), operatorId)
                || Objects.equals(t.getDispatcherId(), operatorId);
        if (!admin && !owner) {
            throw new BizException(403, "只有管理员、创建人或派发人可以执行该操作");
        }
    }

    private void dispatchInternal(TodoItem t, TodoDispatchForm form, Long operatorId) {
        if (form.getAssigneeId() == null) {
            throw new BizException("必须指定负责人");
        }
        Long oldAssignee = t.getAssigneeId();
        LocalDateTime now = LocalDateTime.now();
        // 条件更新：只有仍处于 DRAFT 的待办才能被派发，避免并发重复派发
        int updated = todoMapper.update(null, Wrappers.<TodoItem>lambdaUpdate()
                .eq(TodoItem::getId, t.getId())
                .eq(TodoItem::getDispatchStatus, "DRAFT")
                .set(TodoItem::getAssigneeId, form.getAssigneeId())
                .set(form.getDueTime() != null, TodoItem::getDueTime, form.getDueTime())
                .set(TodoItem::getStatus, "PENDING")
                .set(TodoItem::getNeedReview, 0)
                .set(TodoItem::getDispatchStatus, "DISPATCHED")
                .set(TodoItem::getDispatchedAt, now)
                .set(TodoItem::getDispatcherId, operatorId));
        if (updated == 0) {
            throw new BizException(409, "该待办已派发，请刷新后重试");
        }
        t.setAssigneeId(form.getAssigneeId());
        if (form.getDueTime() != null) {
            t.setDueTime(form.getDueTime());
        }
        t.setStatus("PENDING");
        t.setNeedReview(0);   // 人工派发即视为已确认
        t.setDispatchStatus("DISPATCHED");
        t.setDispatchedAt(now);
        t.setDispatcherId(operatorId);

        notifyService.send(t.getAssigneeId(), "TODO_ASSIGNED",
                "新待办：" + t.getContent(),
                "截止时间：" + (t.getDueTime() == null ? "待定" : t.getDueTime()),
                "TODO", t.getId());

        if (oldAssignee != null && !oldAssignee.equals(t.getAssigneeId())) {
            notifyService.send(oldAssignee, "TODO_REASSIGNED",
                    "任务已改派：" + t.getContent(), "该任务已由他人负责", "TODO", t.getId());
        }

        auditService.record(operatorId, "TODO", "DISPATCH", t.getId(),
                "派发给用户 " + t.getAssigneeId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long id, String target, Long operatorId) {
        TodoItem t = get(id);
        if (!"DISPATCHED".equals(t.getDispatchStatus()) && !"CANCELLED".equals(target)) {
            throw new BizException(409, "待确认的草稿不能直接改执行状态，请先确认派发");
        }
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean isAssignee = Objects.equals(t.getAssigneeId(), operatorId);
        boolean isAdmin = "ADMIN".equals(operator.getRole());
        boolean isOwner = Objects.equals(t.getCreatorId(), operatorId)
                || Objects.equals(t.getDispatcherId(), operatorId);
        if (Set.of("ACCEPTED", "DOING", "DONE").contains(target) && !isAssignee) {
            throw new BizException(403, "只有负责人本人可以执行接单/开始/完成");
        }
        if ("CANCELLED".equals(target) && !isAssignee && !isAdmin && !isOwner) {
            throw new BizException(403, "只有负责人、管理员、创建人或派发人可以取消待办");
        }
        Set<String> allowed = TRANSITIONS.getOrDefault(t.getStatus(), Set.of());
        if (!allowed.contains(target)) {
            throw new BizException("状态不允许从 " + t.getStatus() + " 变为 " + target);
        }
        String from = t.getStatus();
        t.setStatus(target);
        if ("DONE".equals(target)) {
            t.setDoneAt(LocalDateTime.now());
        }
        todoMapper.updateById(t);
        auditService.record(operatorId, "TODO", "STATUS", t.getId(), from + " -> " + target);
    }

    /**
     * 逾期扫描：由定时任务每天 9 点调用，也可手动触发用于演示。
     */
    @Transactional(rollbackFor = Exception.class)
    public int scanOverdue() {
        List<TodoItem> overdue = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .lt(TodoItem::getDueTime, LocalDateTime.now())
                .eq(TodoItem::getDispatchStatus, "DISPATCHED")
                .in(TodoItem::getStatus, "PENDING", "ACCEPTED", "DOING"));
        int count = 0;
        for (TodoItem t : overdue) {
            t.setStatus("OVERDUE");
            todoMapper.updateById(t);
            notifyService.send(t.getAssigneeId(), "TODO_OVERDUE",
                    "待办已逾期：" + t.getContent(),
                    "截止时间：" + t.getDueTime(), "TODO", t.getId());
            count++;
        }
        return count;
    }

    /**
     * 手动纪要重新保存时，先清掉同一版本下还没有确认派发的手动待办，
     * 已派发/已完成的任务不受影响。
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteManualDrafts(Long minutesId) {
        if (minutesId == null) {
            return 0;
        }
        List<TodoItem> drafts = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getMinutesId, minutesId)
                .eq(TodoItem::getSource, "MANUAL")
                .eq(TodoItem::getDispatchStatus, "DRAFT"));
        drafts.forEach(todoMapper::deleteById);
        return drafts.size();
    }

    /**
     * AI 流水线产出的待办草稿落库：source=AI、need_review=1，
     * 必须人工确认后再走 dispatch 才会通知负责人。
     */
    @Transactional(rollbackFor = Exception.class)
    public int createAiTodos(Long meetingId, Long minutesId,
                             List<com.zhanshuihua.meeting.ai.pipeline.TodoDraft> drafts, Long creatorId) {
        int count = 0;
        for (com.zhanshuihua.meeting.ai.pipeline.TodoDraft d : drafts) {
            TodoItem t = new TodoItem();
            t.setMeetingId(meetingId);
            t.setMinutesId(minutesId);
            t.setAssigneeId(d.getAssigneeId());
            t.setCreatorId(creatorId);
            t.setContent(d.getContent().length() > 500 ? d.getContent().substring(0, 500) : d.getContent());
            t.setDueTime(d.getDueTime());
            t.setPriority(normalizePriority(d.getPriority()));
            t.setStatus("PENDING");
            t.setSource("AI");
            t.setConfidence(d.getConfidence());
            t.setSourceQuote(d.getQuote() == null ? null
                    : (d.getQuote().length() > 500 ? d.getQuote().substring(0, 500) : d.getQuote()));
            t.setNeedReview(1);
            t.setDispatchStatus("DRAFT");
            todoMapper.insert(t);
            count++;
        }
        auditService.record(creatorId, "TODO", "AI_CREATE", minutesId, "AI 生成 " + count + " 条待办草稿");
        return count;
    }

    private String normalizePriority(String priority) {
        if (!StringUtils.hasText(priority)) {
            return "NORMAL";
        }
        String p = priority.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(p) ? p : "NORMAL";
    }

    private List<TodoVO> toVOList(List<TodoItem> items) {
        if (items.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> userIds = new HashSet<>();
        items.forEach(t -> {
            if (t.getAssigneeId() != null) {
                userIds.add(t.getAssigneeId());
            }
            if (t.getCreatorId() != null) {
                userIds.add(t.getCreatorId());
            }
            if (t.getDispatcherId() != null) {
                userIds.add(t.getDispatcherId());
            }
        });
        Map<Long, String> names = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getName, (a, b) -> a));

        Set<Long> meetingIds = items.stream().map(TodoItem::getMeetingId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> titles = meetingIds.isEmpty() ? Collections.emptyMap()
                : meetingMapper.selectBatchIds(meetingIds).stream()
                        .collect(Collectors.toMap(Meeting::getId, Meeting::getTitle, (a, b) -> a));

        List<TodoVO> result = new ArrayList<>();
        for (TodoItem t : items) {
            TodoVO vo = new TodoVO();
            vo.setId(t.getId());
            vo.setMeetingId(t.getMeetingId());
            vo.setMinutesId(t.getMinutesId());
            vo.setMeetingTitle(t.getMeetingId() == null ? null : titles.get(t.getMeetingId()));
            vo.setAssigneeId(t.getAssigneeId());
            vo.setAssigneeName(t.getAssigneeId() == null ? null : names.get(t.getAssigneeId()));
            vo.setCreatorId(t.getCreatorId());
            vo.setCreatorName(t.getCreatorId() == null ? null : names.get(t.getCreatorId()));
            vo.setContent(t.getContent());
            vo.setDetail(t.getDetail());
            vo.setDueTime(t.getDueTime());
            vo.setPriority(t.getPriority());
            vo.setStatus(t.getStatus());
            vo.setSource(t.getSource());
            vo.setConfidence(t.getConfidence());
            vo.setSourceQuote(t.getSourceQuote());
            vo.setNeedReview(t.getNeedReview());
            vo.setDispatchStatus(t.getDispatchStatus());
            vo.setDispatcherId(t.getDispatcherId());
            vo.setDispatcherName(t.getDispatcherId() == null ? null : names.get(t.getDispatcherId()));
            vo.setDispatchedAt(t.getDispatchedAt());
            vo.setDoneAt(t.getDoneAt());
            vo.setCreatedAt(t.getCreatedAt());
            result.add(vo);
        }
        return result;
    }
}
