package com.zhanshuihua.meeting.auth.controller;

import com.zhanshuihua.meeting.auth.AuthController;
import com.zhanshuihua.meeting.auth.AuthService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.GlobalExceptionHandler;
import com.zhanshuihua.meeting.org.dto.UserVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTest {

    private AuthService authService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private UserVO user() {
        UserVO user = new UserVO();
        user.setId(1L);
        user.setName("陈志强");
        user.setAccount("chen");
        user.setRole("ADMIN");
        user.setStatus(1);
        return user;
    }

    @Test
    @DisplayName("正确账号密码登录成功并写入 Session 与 Cookie")
    void loginSuccessWritesSessionAndCookie() throws Exception {
        when(authService.login(any())).thenReturn(user());

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"chen\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.name").value("陈志强"))
                .andExpect(cookie().value("meeting_user_id", "1"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertEquals(1L, session.getAttribute("loginUserId"));
        assertEquals("陈志强", session.getAttribute("loginUserName"));
    }

    @Test
    @DisplayName("错误密码返回 401")
    void loginWrongPasswordReturns401() throws Exception {
        when(authService.login(any())).thenThrow(new BizException(401, "账号或密码错误"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"chen\",\"password\":\"bad\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    @DisplayName("停用账号返回 403")
    void loginDisabledAccountReturns403() throws Exception {
        when(authService.login(any())).thenThrow(new BizException(403, "账号已停用"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"chen\",\"password\":\"123456\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("没有 Session 时查询当前用户返回 401")
    void sessionWithoutLoginReturns401() throws Exception {
        mockMvc.perform(get("/api/auth/session"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    @DisplayName("有 Session 时返回当前用户")
    void sessionWithLoginReturnsCurrentUser() throws Exception {
        when(authService.currentUser(1L)).thenReturn(user());

        mockMvc.perform(get("/api/auth/session").sessionAttr("loginUserId", 1L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account").value("chen"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"));
    }
}
