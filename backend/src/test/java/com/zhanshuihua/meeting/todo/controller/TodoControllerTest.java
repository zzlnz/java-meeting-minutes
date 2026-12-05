package com.zhanshuihua.meeting.todo.controller;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.GlobalExceptionHandler;
import com.zhanshuihua.meeting.todo.service.TodoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TodoControllerTest {

    private TodoService todoService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        todoService = mock(TodoService.class);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new TodoController(todoService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    @DisplayName("派发待办缺少 operatorId 返回 400")
    void dispatchWithoutOperatorIdReturns400() throws Exception {
        mockMvc.perform(post("/api/todo/1/dispatch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("缺少参数：operatorId"));
    }

    @Test
    @DisplayName("派发待办缺少负责人返回 400")
    void dispatchWithoutAssigneeReturns400() throws Exception {
        mockMvc.perform(post("/api/todo/1/dispatch")
                        .param("operatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("必须指定负责人"));
    }

    @Test
    @DisplayName("重复派发返回 409")
    void dispatchDuplicateReturns409() throws Exception {
        doThrow(new BizException(409, "该待办已派发，请刷新后重试"))
                .when(todoService).dispatch(eq(1L), any(), eq(1L));

        mockMvc.perform(post("/api/todo/1/dispatch")
                        .param("operatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    @DisplayName("越权派发返回 403")
    void dispatchForbiddenReturns403() throws Exception {
        doThrow(new BizException(403, "无权派发该待办"))
                .when(todoService).dispatch(eq(1L), any(), eq(8L));

        mockMvc.perform(post("/api/todo/1/dispatch")
                        .param("operatorId", "8")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":2}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("创建待办内容为空返回 400")
    void createWithBlankContentReturns400() throws Exception {
        mockMvc.perform(post("/api/todo")
                        .param("creatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("待办内容不能为空"));
    }

    @Test
    @DisplayName("非负责人完成任务返回 403")
    void completeByNonOwnerReturns403() throws Exception {
        doThrow(new BizException(403, "只有负责人本人可以执行"))
                .when(todoService).changeStatus(eq(1L), eq("DONE"), eq(8L));

        mockMvc.perform(post("/api/todo/1/status")
                        .param("status", "DONE")
                        .param("operatorId", "8"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("负责人开始待办成功")
    void startTodoSuccess() throws Exception {
        mockMvc.perform(post("/api/todo/1/status")
                        .param("status", "DOING")
                        .param("operatorId", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(todoService).changeStatus(1L, "DOING", 2L);
    }

    @Test
    @DisplayName("手动逾期扫描非管理员返回 403")
    void scanOverdueByNonAdminReturns403() throws Exception {
        doThrow(new BizException(403, "只有管理员可以手动触发逾期扫描"))
                .when(todoService).scanOverdue(8L);

        mockMvc.perform(post("/api/todo/scan-overdue").param("operatorId", "8"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }
}
