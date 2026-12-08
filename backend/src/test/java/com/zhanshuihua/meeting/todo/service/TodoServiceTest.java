package com.zhanshuihua.meeting.todo.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.zhanshuihua.meeting.ai.pipeline.TodoDraft;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.dto.TodoDispatchForm;
import com.zhanshuihua.meeting.todo.entity.TodoItem;
import com.zhanshuihua.meeting.todo.mapper.TodoItemMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("TodoService 状态机")
class TodoServiceTest {

    private TodoItemMapper todoMapper;
    private SysUserMapper userMapper;
    private NotifyService notifyService;
    private TodoService service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), TodoItem.class);
    }

    @BeforeEach
    void setUp() {
        todoMapper = mock(TodoItemMapper.class);
        userMapper = mock(SysUserMapper.class);
        notifyService = mock(NotifyService.class);
        service = new TodoService(todoMapper, mock(MeetingMapper.class), userMapper,
                notifyService, mock(AuditService.class));
    }

    @Test
    @DisplayName("负责人可以接单")
    void assigneeCanAccept() {
        TodoItem todo = todo("PENDING", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(2L)).thenReturn(user(2L, "EMPLOYEE"));

        service.changeStatus(1L, "ACCEPTED", 2L);

        assertEquals("ACCEPTED", todo.getStatus());
        verify(todoMapper).updateById(todo);
    }

    @Test
    @DisplayName("非负责人不能接单")
    void nonAssigneeCannotAccept() {
        TodoItem todo = todo("PENDING", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(3L)).thenReturn(user(3L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ACCEPTED", 3L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("完成任务写入完成时间")
    void completingWritesDoneAt() {
        TodoItem todo = todo("DOING", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(2L)).thenReturn(user(2L, "EMPLOYEE"));

        service.changeStatus(1L, "DONE", 2L);

        assertEquals("DONE", todo.getStatus());
        assertNotNull(todo.getDoneAt());
    }

    @Test
    @DisplayName("非法流转被拒绝")
    void illegalTransitionRejected() {
        TodoItem todo = todo("PENDING", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(2L)).thenReturn(user(2L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "DONE", 2L));

        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("状态不允许"));
    }

    @Test
    @DisplayName("待确认草稿不能直接改执行状态")
    void draftCannotChangeExecutionStatus() {
        TodoItem todo = todo("PENDING", "DRAFT", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "ACCEPTED", 2L));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("创建人可以取消待办")
    void creatorCanCancel() {
        TodoItem todo = todo("PENDING", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));

        service.changeStatus(1L, "CANCELLED", 1L);

        assertEquals("CANCELLED", todo.getStatus());
    }

    @Test
    @DisplayName("已派发的待办不能重复派发")
    void dispatchedTodoCannotDispatchAgain() {
        TodoItem todo = todo("PENDING", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);

        BizException ex = assertThrows(BizException.class,
                () -> service.dispatch(1L, dispatchForm(2L), 1L));

        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("已派发"));
    }

    @Test
    @DisplayName("非创建人不能确认派发")
    void nonCreatorCannotDispatch() {
        TodoItem todo = todo("PENDING", "DRAFT", null, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(2L)).thenReturn(user(2L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.dispatch(1L, dispatchForm(2L), 2L));

        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("创建人确认后草稿变为已派发")
    void creatorDispatchMarksDispatched() {
        TodoItem todo = todo("PENDING", "DRAFT", null, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(todoMapper.update(isNull(), any())).thenReturn(1);

        service.dispatch(1L, dispatchForm(2L), 1L);

        assertEquals("DISPATCHED", todo.getDispatchStatus());
        assertEquals(2L, todo.getAssigneeId());
        verify(todoMapper).update(isNull(), any());
        verify(notifyService).send(eq(2L), eq("TODO_ASSIGNED"), anyString(), anyString(),
                eq("TODO"), eq(1L));
    }

    @Test
    @DisplayName("并发派发时条件更新失败返回 409")
    void dispatchCasConflictRejected() {
        TodoItem todo = todo("PENDING", "DRAFT", null, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));
        when(todoMapper.update(isNull(), any())).thenReturn(0);

        BizException ex = assertThrows(BizException.class,
                () -> service.dispatch(1L, dispatchForm(2L), 1L));

        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("批量派发空列表被拒绝")
    void batchDispatchEmptyRejected() {
        BizException ex = assertThrows(BizException.class,
                () -> service.batchDispatch(java.util.List.of(), 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("派发缺少负责人被拒绝")
    void dispatchWithoutAssigneeRejected() {
        TodoItem todo = todo("PENDING", "DRAFT", null, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(1L)).thenReturn(user(1L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.dispatch(1L, dispatchForm(null), 1L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("已取消待办不能再取消")
    void cancelCancelledRejected() {
        TodoItem todo = todo("CANCELLED", "DISPATCHED", 2L, 1L);
        when(todoMapper.selectById(1L)).thenReturn(todo);
        when(userMapper.selectById(2L)).thenReturn(user(2L, "EMPLOYEE"));

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(1L, "CANCELLED", 2L));

        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("重新生成时跳过与已派发待办同内容的草稿")
    void createAiTodosSkipsContentAlreadyDispatched() {
        TodoItem dispatched = aiTodo(2L, 7L, "DISPATCHED", "完成接口文档");
        when(todoMapper.selectList(any())).thenReturn(List.of(dispatched));

        int count = service.createAiTodos(9L, 7L,
                List.of(draft("完成接口文档"), draft("补齐测试用例")), 1L);

        assertEquals(1, count);
        verify(todoMapper, times(1)).insert(any(TodoItem.class));
    }

    @Test
    @DisplayName("重新生成时跳过与已派发待办近似重复的草稿")
    void createAiTodosSkipsNearDuplicateOfDispatched() {
        TodoItem dispatched = aiTodo(2L, 7L, "DISPATCHED",
                "对接业务部门收集需求反馈，统一确认和记录，避免信息不对等。");
        when(todoMapper.selectList(any())).thenReturn(List.of(dispatched));

        int count = service.createAiTodos(9L, 7L,
                List.of(draft("对接业务部门收集需求反馈，统一确认和记录，避免信息不对齐。")), 1L);

        assertEquals(0, count);
        verify(todoMapper, never()).insert(any(TodoItem.class));
    }

    @Test
    @DisplayName("重新生成时删除同纪要下未派发的 AI 草稿")
    void createAiTodosDeletesUndispatchedDrafts() {
        TodoItem oldDraft = aiTodo(1L, 7L, "DRAFT", "旧草稿");
        when(todoMapper.selectList(any())).thenReturn(List.of(oldDraft));

        service.createAiTodos(9L, 7L, List.of(draft("新草稿")), 1L);

        verify(todoMapper).deleteBatchIds(List.of(1L));
    }

    @Test
    @DisplayName("重新生成时不删除已派发的待办")
    void createAiTodosKeepsDispatchedTodos() {
        TodoItem oldDraft = aiTodo(1L, 7L, "DRAFT", "旧草稿");
        TodoItem dispatched = aiTodo(2L, 7L, "DISPATCHED", "已派发的事");
        when(todoMapper.selectList(any())).thenReturn(List.of(oldDraft, dispatched));

        service.createAiTodos(9L, 7L, List.of(draft("新草稿")), 1L);

        verify(todoMapper).deleteBatchIds(List.of(1L));
    }

    private TodoItem aiTodo(Long id, Long minutesId, String dispatchStatus, String content) {
        TodoItem todo = new TodoItem();
        todo.setId(id);
        todo.setMeetingId(9L);
        todo.setMinutesId(minutesId);
        todo.setSource("AI");
        todo.setDispatchStatus(dispatchStatus);
        todo.setStatus("PENDING");
        todo.setContent(content);
        return todo;
    }

    private TodoDraft draft(String content) {
        TodoDraft draft = new TodoDraft();
        draft.setContent(content);
        return draft;
    }

    private TodoDispatchForm dispatchForm(Long assigneeId) {
        TodoDispatchForm form = new TodoDispatchForm();
        form.setAssigneeId(assigneeId);
        return form;
    }

    private TodoItem todo(String status, String dispatchStatus, Long assigneeId, Long creatorId) {
        TodoItem todo = new TodoItem();
        todo.setId(1L);
        todo.setStatus(status);
        todo.setDispatchStatus(dispatchStatus);
        todo.setAssigneeId(assigneeId);
        todo.setCreatorId(creatorId);
        return todo;
    }

    private SysUser user(Long id, String role) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setRole(role);
        return user;
    }
}
