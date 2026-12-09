package com.zhanshuihua.meeting.todo.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.common.TextSimilarity;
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
        LambdaQueryWrapper<TodoItem> queryWrapper = Wrappers.<TodoItem>lambdaQuery();
        if (viewerId != null) {
            SysUser viewer = userMapper.selectById(viewerId);
            if (viewer == null) {
                throw new BizException(401, "操作人不存在");
            }
            boolean manager = "ADMIN".equals(viewer.getRole()) || "MANAGER".equals(viewer.getRole());
            if (!manager) {
                // 普通员工只能看到与自己相关的待办：负责人、创建人或派发人
                queryWrapper.and(w -> w.eq(TodoItem::getAssigneeId, viewerId)
                        .or().eq(TodoItem::getCreatorId, viewerId)
                        .or().eq(TodoItem::getDispatcherId, viewerId));
            }
        }
        if (assigneeId != null) {
            queryWrapper.eq(TodoItem::getAssigneeId, assigneeId);
        }
        if (StringUtils.hasText(status)) {
            queryWrapper.eq(TodoItem::getStatus, status.trim());
        }
        if (StringUtils.hasText(dispatchStatus)) {
            queryWrapper.eq(TodoItem::getDispatchStatus, dispatchStatus.trim());
            if ("DRAFT".equals(dispatchStatus.trim())) {
                queryWrapper.ne(TodoItem::getStatus, "CANCELLED");
            }
        }
        if (meetingId != null) {
            queryWrapper.eq(TodoItem::getMeetingId, meetingId);
        }
        if (creatorId != null) {
            queryWrapper.eq(TodoItem::getCreatorId, creatorId);
        }
        if (StringUtils.hasText(keyword)) {
            queryWrapper.like(TodoItem::getContent, keyword.trim());
        }
        queryWrapper.orderByDesc(TodoItem::getId);

        long safePage = Math.max(page, 1);
        long safeSize = Math.min(Math.max(size, 1), 100);
        Page<TodoItem> pageResult = todoMapper.selectPage(new Page<>(safePage, safeSize), queryWrapper);
        return PageResult.of(pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), toVOList(pageResult.getRecords()));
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
        TodoItem todo = todoMapper.selectById(id);
        if (todo == null) {
            throw new BizException(404, "待办不存在");
        }
        return todo;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(TodoForm form, Long creatorId) {
        TodoItem todo = new TodoItem();
        todo.setMeetingId(form.getMeetingId());
        todo.setMinutesId(form.getMinutesId());
        todo.setAssigneeId(form.getAssigneeId());
        todo.setCreatorId(creatorId == null ? 1L : creatorId);
        todo.setContent(form.getContent().trim());
        todo.setDetail(form.getDetail());
        todo.setDueTime(form.getDueTime());
        todo.setPriority(normalizePriority(form.getPriority()));
        todo.setStatus("PENDING");
        todo.setSource(StringUtils.hasText(form.getSource()) ? form.getSource() : "MANUAL");
        todo.setConfidence(form.getConfidence());
        todo.setSourceQuote(form.getSourceQuote());
        todo.setNeedReview(form.getNeedReview() == null ? 0 : form.getNeedReview());
        todo.setDispatchStatus("DRAFT");
        todoMapper.insert(todo);

        auditService.record(todo.getCreatorId(), "TODO", "CREATE", todo.getId(), todo.getContent());

        if (Boolean.TRUE.equals(form.getDispatchNow())) {
            if (form.getAssigneeId() == null) {
                throw new BizException("直接派发必须指定负责人");
            }
            TodoDispatchForm df = new TodoDispatchForm();
            df.setAssigneeId(form.getAssigneeId());
            df.setDueTime(form.getDueTime());
            dispatchInternal(todo, df, creatorId);
        }
        return todo.getId();
    }

    public void update(Long id, TodoForm form, Long operatorId) {
        TodoItem todo = get(id);
        checkManagePermission(todo, operatorId);
        if ("DONE".equals(todo.getStatus())) {
            throw new BizException("已完成的待办不能修改");
        }
        if (StringUtils.hasText(form.getContent())) {
            todo.setContent(form.getContent().trim());
        }
        if (form.getDetail() != null) {
            todo.setDetail(form.getDetail());
        }
        if (form.getDueTime() != null) {
            todo.setDueTime(form.getDueTime());
        }
        if (StringUtils.hasText(form.getPriority())) {
            todo.setPriority(normalizePriority(form.getPriority()));
        }
        if (form.getAssigneeId() != null) {
            todo.setAssigneeId(form.getAssigneeId());
        }
        todoMapper.updateById(todo);
    }

    public void delete(Long id, Long operatorId) {
        TodoItem todo = get(id);
        checkManagePermission(todo, operatorId);
        if (!"CANCELLED".equals(todo.getStatus()) && !"PENDING".equals(todo.getStatus())) {
            throw new BizException("只有待接收或已取消的待办可以删除");
        }
        todoMapper.deleteById(id);
    }

    /**
     * 派发：改待办 + 发通知 + 写审计，必须在同一个事务里。
     */
    @Transactional(rollbackFor = Exception.class)
    public void dispatch(Long id, TodoDispatchForm form, Long operatorId) {
        TodoItem todo = get(id);
        if (!"DRAFT".equals(todo.getDispatchStatus())) {
            throw new BizException(409, "该待办已派发，如需换人请使用“改派”");
        }
        if (!"PENDING".equals(todo.getStatus()) && !"OVERDUE".equals(todo.getStatus())) {
            throw new BizException(409, "当前状态不可派发：" + todo.getStatus());
        }
        checkConfirmPermission(todo, operatorId);
        dispatchInternal(todo, form, operatorId);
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
            TodoItem todo = get(form.getId());
            if (!"DRAFT".equals(todo.getDispatchStatus())) {
                throw new BizException(409, "待办 " + todo.getId() + " 已派发，不能重复派发");
            }
            if (!"PENDING".equals(todo.getStatus()) && !"OVERDUE".equals(todo.getStatus())) {
                throw new BizException(409, "待办 " + todo.getId() + " 当前状态不可派发");
            }
            checkConfirmPermission(todo, operatorId);
            dispatchInternal(todo, form, operatorId);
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
        TodoItem todo = get(id);
        if (!"DISPATCHED".equals(todo.getDispatchStatus())) {
            throw new BizException(409, "该待办尚未派发，请使用“确认派发”");
        }
        if ("DONE".equals(todo.getStatus()) || "CANCELLED".equals(todo.getStatus())) {
            throw new BizException(409, "已完成或已取消的待办不能改派");
        }
        if (form.getAssigneeId() == null) {
            throw new BizException("必须指定新的负责人");
        }
        checkManagePermission(todo, operatorId);
        Long oldAssignee = todo.getAssigneeId();
        todo.setAssigneeId(form.getAssigneeId());
        if (form.getDueTime() != null) {
            todo.setDueTime(form.getDueTime());
        }
        todo.setStatus("PENDING");
        todo.setDispatchedAt(LocalDateTime.now());
        todo.setDispatcherId(operatorId);
        todoMapper.updateById(todo);

        notifyService.send(todo.getAssigneeId(), "TODO_ASSIGNED",
                "新待办：" + todo.getContent(),
                "截止时间：" + (todo.getDueTime() == null ? "待定" : todo.getDueTime()),
                "TODO", todo.getId());
        if (oldAssignee != null && !oldAssignee.equals(todo.getAssigneeId())) {
            notifyService.send(oldAssignee, "TODO_REASSIGNED",
                    "任务已改派：" + todo.getContent(), "该任务已由他人负责", "TODO", todo.getId());
        }
        auditService.record(operatorId, "TODO", "REASSIGN", todo.getId(),
                "改派给用户 " + todo.getAssigneeId());
    }

    private void checkConfirmPermission(TodoItem todo, Long operatorId) {
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(operator.getRole());
        if (!admin && !Objects.equals(todo.getCreatorId(), operatorId)) {
            throw new BizException(403, "只有会议组织者或管理员可以确认派发");
        }
    }

    private void checkManagePermission(TodoItem todo, Long operatorId) {
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(operator.getRole());
        boolean owner = Objects.equals(todo.getCreatorId(), operatorId)
                || Objects.equals(todo.getDispatcherId(), operatorId);
        if (!admin && !owner) {
            throw new BizException(403, "只有管理员、创建人或派发人可以执行该操作");
        }
    }

    private void dispatchInternal(TodoItem todo, TodoDispatchForm form, Long operatorId) {
        if (form.getAssigneeId() == null) {
            throw new BizException("必须指定负责人");
        }
        Long oldAssignee = todo.getAssigneeId();
        LocalDateTime now = LocalDateTime.now();
        // 条件更新：只有仍处于 DRAFT 的待办才能被派发，避免并发重复派发
        int updated = todoMapper.update(null, Wrappers.<TodoItem>lambdaUpdate()
                .eq(TodoItem::getId, todo.getId())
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
        todo.setAssigneeId(form.getAssigneeId());
        if (form.getDueTime() != null) {
            todo.setDueTime(form.getDueTime());
        }
        todo.setStatus("PENDING");
        todo.setNeedReview(0);   // 人工派发即视为已确认
        todo.setDispatchStatus("DISPATCHED");
        todo.setDispatchedAt(now);
        todo.setDispatcherId(operatorId);

        notifyService.send(todo.getAssigneeId(), "TODO_ASSIGNED",
                "新待办：" + todo.getContent(),
                "截止时间：" + (todo.getDueTime() == null ? "待定" : todo.getDueTime()),
                "TODO", todo.getId());

        if (oldAssignee != null && !oldAssignee.equals(todo.getAssigneeId())) {
            notifyService.send(oldAssignee, "TODO_REASSIGNED",
                    "任务已改派：" + todo.getContent(), "该任务已由他人负责", "TODO", todo.getId());
        }

        auditService.record(operatorId, "TODO", "DISPATCH", todo.getId(),
                "派发给用户 " + todo.getAssigneeId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long id, String target, Long operatorId) {
        TodoItem todo = get(id);
        if (!"DISPATCHED".equals(todo.getDispatchStatus()) && !"CANCELLED".equals(target)) {
            throw new BizException(409, "待确认的草稿不能直接改执行状态，请先确认派发");
        }
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean isAssignee = Objects.equals(todo.getAssigneeId(), operatorId);
        boolean isAdmin = "ADMIN".equals(operator.getRole());
        boolean isOwner = Objects.equals(todo.getCreatorId(), operatorId)
                || Objects.equals(todo.getDispatcherId(), operatorId);
        if (Set.of("ACCEPTED", "DOING", "DONE").contains(target) && !isAssignee) {
            throw new BizException(403, "只有负责人本人可以执行接单/开始/完成");
        }
        if ("CANCELLED".equals(target) && !isAssignee && !isAdmin && !isOwner) {
            throw new BizException(403, "只有负责人、管理员、创建人或派发人可以取消待办");
        }
        Set<String> allowed = TRANSITIONS.getOrDefault(todo.getStatus(), Set.of());
        if (!allowed.contains(target)) {
            throw new BizException("状态不允许从 " + todo.getStatus() + " 变为 " + target);
        }
        String from = todo.getStatus();
        todo.setStatus(target);
        if ("DONE".equals(target)) {
            todo.setDoneAt(LocalDateTime.now());
        }
        todoMapper.updateById(todo);
        auditService.record(operatorId, "TODO", "STATUS", todo.getId(), from + " -> " + target);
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
        for (TodoItem todo : overdue) {
            todo.setStatus("OVERDUE");
            todoMapper.updateById(todo);
            notifyService.send(todo.getAssigneeId(), "TODO_OVERDUE",
                    "待办已逾期：" + todo.getContent(),
                    "截止时间：" + todo.getDueTime(), "TODO", todo.getId());
            count++;
        }
        return count;
    }

    /** 手动触发逾期扫描：只允许管理员操作 */
    public int scanOverdue(Long operatorId) {
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        if (!"ADMIN".equals(operator.getRole())) {
            throw new BizException(403, "只有管理员可以手动触发逾期扫描");
        }
        return scanOverdue();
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

    private record ExistingTodo(String content, Long assigneeId) {
    }

    /**
     * AI 流水线产出的待办草稿落库：source=AI、need_review=1，
     * 必须人工确认后再走 dispatch 才会通知负责人。
     */
    @Transactional(rollbackFor = Exception.class)
    public int createAiTodos(Long meetingId, Long minutesId,
                             List<com.zhanshuihua.meeting.ai.pipeline.TodoDraft> drafts, Long creatorId) {
        List<TodoItem> existing = todoMapper.selectList(Wrappers.<TodoItem>lambdaQuery()
                .eq(TodoItem::getMeetingId, meetingId));

        List<Long> staleDraftIds = new ArrayList<>();
        List<ExistingTodo> existingTodos = new ArrayList<>();
        Set<Long> userIds = new HashSet<>();
        if (existing != null) {
            for (TodoItem item : existing) {
                boolean sameAiDraft = !"DISPATCHED".equals(item.getDispatchStatus())
                        && "AI".equals(item.getSource())
                        && Objects.equals(minutesId, item.getMinutesId());
                if (sameAiDraft) {
                    staleDraftIds.add(item.getId());
                } else if (!"CANCELLED".equals(item.getStatus()) && StringUtils.hasText(item.getContent())) {
                    existingTodos.add(new ExistingTodo(item.getContent(), item.getAssigneeId()));
                    if (item.getAssigneeId() != null) {
                        userIds.add(item.getAssigneeId());
                    }
                }
            }
        }
        if (!staleDraftIds.isEmpty()) {
            todoMapper.deleteBatchIds(staleDraftIds);
        }

        Set<String> knownNames = new HashSet<>();
        if (drafts != null) {
            for (com.zhanshuihua.meeting.ai.pipeline.TodoDraft d : drafts) {
                if (d == null) {
                    continue;
                }
                if (StringUtils.hasText(d.getAssigneeName())) {
                    knownNames.add(d.getAssigneeName().trim());
                }
                if (d.getAssigneeId() != null) {
                    userIds.add(d.getAssigneeId());
                }
            }
        }
        if (!userIds.isEmpty()) {
            List<SysUser> users = userMapper.selectBatchIds(userIds);
            if (users != null) {
                for (SysUser u : users) {
                    if (u != null && StringUtils.hasText(u.getName())) {
                        knownNames.add(u.getName().trim());
                    }
                }
            }
        }

        int count = 0;
        if (drafts != null) {
            for (com.zhanshuihua.meeting.ai.pipeline.TodoDraft d : drafts) {
                if (d == null || !StringUtils.hasText(d.getContent())) {
                    continue;
                }
                if (isDuplicateOfExisting(existingTodos, d, knownNames)) {
                    continue;
                }
                TodoItem todo = new TodoItem();
                todo.setMeetingId(meetingId);
                todo.setMinutesId(minutesId);
                todo.setAssigneeId(d.getAssigneeId());
                todo.setCreatorId(creatorId);
                String content = d.getContent().trim();
                todo.setContent(content.length() > 500 ? content.substring(0, 500) : content);
                todo.setDueTime(d.getDueTime());
                todo.setPriority(normalizePriority(d.getPriority()));
                todo.setStatus("PENDING");
                todo.setSource("AI");
                todo.setConfidence(d.getConfidence());
                todo.setSourceQuote(d.getQuote() == null ? null
                        : (d.getQuote().length() > 500 ? d.getQuote().substring(0, 500) : d.getQuote()));
                todo.setSourceFile(StringUtils.hasText(d.getSourceFile())
                        ? (d.getSourceFile().length() > 255 ? d.getSourceFile().substring(0, 255) : d.getSourceFile())
                        : null);
                todo.setNeedReview(1);
                todo.setDispatchStatus("DRAFT");
                todoMapper.insert(todo);
                existingTodos.add(new ExistingTodo(todo.getContent(), todo.getAssigneeId()));
                count++;
            }
        }
        auditService.record(creatorId, "TODO", "AI_CREATE", minutesId, "AI 生成 " + count + " 条待办草稿");
        return count;
    }

    private boolean isDuplicateOfExisting(List<ExistingTodo> existingTodos,
                                          com.zhanshuihua.meeting.ai.pipeline.TodoDraft draft,
                                          Set<String> knownNames) {
        for (ExistingTodo existing : existingTodos) {
            boolean bothAssignedDifferent = existing.assigneeId() != null
                    && draft.getAssigneeId() != null
                    && !Objects.equals(existing.assigneeId(), draft.getAssigneeId());
            boolean dup = bothAssignedDifferent
                    ? TextSimilarity.isNearDuplicate(existing.content(), draft.getContent())
                    : TextSimilarity.isNearDuplicate(existing.content(), draft.getContent(), knownNames);
            if (dup) {
                return true;
            }
        }
        return false;
    }

    private String normalizePriority(String priority) {
        if (!StringUtils.hasText(priority)) {
            return "NORMAL";
        }
        String normalizedPriority = priority.trim().toUpperCase();
        return Set.of("HIGH", "NORMAL", "LOW").contains(normalizedPriority) ? normalizedPriority : "NORMAL";
    }

    private List<TodoVO> toVOList(List<TodoItem> items) {
        if (items.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> userIds = new HashSet<>();
        items.forEach(todo -> {
            if (todo.getAssigneeId() != null) {
                userIds.add(todo.getAssigneeId());
            }
            if (todo.getCreatorId() != null) {
                userIds.add(todo.getCreatorId());
            }
            if (todo.getDispatcherId() != null) {
                userIds.add(todo.getDispatcherId());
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
        for (TodoItem todo : items) {
            TodoVO vo = new TodoVO();
            vo.setId(todo.getId());
            vo.setMeetingId(todo.getMeetingId());
            vo.setMinutesId(todo.getMinutesId());
            vo.setMeetingTitle(todo.getMeetingId() == null ? null : titles.get(todo.getMeetingId()));
            vo.setAssigneeId(todo.getAssigneeId());
            vo.setAssigneeName(todo.getAssigneeId() == null ? null : names.get(todo.getAssigneeId()));
            vo.setCreatorId(todo.getCreatorId());
            vo.setCreatorName(todo.getCreatorId() == null ? null : names.get(todo.getCreatorId()));
            vo.setContent(todo.getContent());
            vo.setDetail(todo.getDetail());
            vo.setDueTime(todo.getDueTime());
            vo.setPriority(todo.getPriority());
            vo.setStatus(todo.getStatus());
            vo.setSource(todo.getSource());
            vo.setConfidence(todo.getConfidence());
            vo.setSourceQuote(todo.getSourceQuote());
            vo.setSourceFile(todo.getSourceFile());
            vo.setNeedReview(todo.getNeedReview());
            vo.setDispatchStatus(todo.getDispatchStatus());
            vo.setDispatcherId(todo.getDispatcherId());
            vo.setDispatcherName(todo.getDispatcherId() == null ? null : names.get(todo.getDispatcherId()));
            vo.setDispatchedAt(todo.getDispatchedAt());
            vo.setDoneAt(todo.getDoneAt());
            vo.setCreatedAt(todo.getCreatedAt());
            result.add(vo);
        }
        return result;
    }
}
