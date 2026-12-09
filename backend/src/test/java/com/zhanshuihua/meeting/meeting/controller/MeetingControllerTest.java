package com.zhanshuihua.meeting.meeting.controller;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.GlobalExceptionHandler;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MeetingControllerTest {

    private MeetingService meetingService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        meetingService = mock(MeetingService.class);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new MeetingController(meetingService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    @DisplayName("创建会议缺少开始时间返回 400")
    void createWithoutStartTimeReturns400() throws Exception {
        mockMvc.perform(post("/api/meeting")
                        .param("organizerId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"周会\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("创建会议缺少 organizerId 返回 400")
    void createWithoutOrganizerIdReturns400() throws Exception {
        mockMvc.perform(post("/api/meeting")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"周会\",\"startTime\":\"2026-11-27 10:00:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("缺少参数：organizerId"));
    }

    @Test
    @DisplayName("创建会议成功返回会议 id")
    void createValidMeetingReturnsId() throws Exception {
        when(meetingService.create(any(), eq(1L))).thenReturn(99L);

        mockMvc.perform(post("/api/meeting")
                        .param("organizerId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"周会\",\"startTime\":\"2026-11-27 10:00:00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(99));
    }

    @Test
    @DisplayName("非法状态流转返回 400")
    void changeStatusInvalidReturns400() throws Exception {
        doThrow(new BizException(400, "状态不允许从 DRAFT 变为 PUBLISHED"))
                .when(meetingService).changeStatus(eq(1L), eq("PUBLISHED"), eq(1L));

        mockMvc.perform(post("/api/meeting/1/status")
                        .param("status", "PUBLISHED")
                        .param("operatorId", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("合法状态流转成功")
    void changeStatusValidReturnsOk() throws Exception {
        mockMvc.perform(post("/api/meeting/1/status")
                        .param("status", "ONGOING")
                        .param("operatorId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(meetingService).changeStatus(1L, "ONGOING", 1L);
    }

    @Test
    @DisplayName("更新会议缺少 userId 返回 400")
    void updateWithoutUserIdReturns400() throws Exception {
        mockMvc.perform(put("/api/meeting/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"周会\",\"startTime\":\"2026-11-27 10:00:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("缺少参数：userId"));
    }

    @Test
    @DisplayName("删除会议缺少 operatorId 返回 400")
    void deleteWithoutOperatorIdReturns400() throws Exception {
        mockMvc.perform(delete("/api/meeting/1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("缺少参数：operatorId"));
    }

    @Test
    @DisplayName("删除会议成功返回 ok")
    void deleteValidMeetingReturnsOk() throws Exception {
        mockMvc.perform(delete("/api/meeting/1")
                        .param("operatorId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(meetingService).delete(1L, 1L);
    }

    @Test
    @DisplayName("状态流转越权返回 403")
    void changeStatusForbiddenReturns403() throws Exception {
        doThrow(new BizException(403, "无权操作该会议"))
                .when(meetingService).changeStatus(anyLong(), any(), anyLong());

        mockMvc.perform(post("/api/meeting/1/status")
                        .param("status", "ONGOING")
                        .param("operatorId", "8"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }
}
