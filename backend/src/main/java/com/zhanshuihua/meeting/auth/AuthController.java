package com.zhanshuihua.meeting.auth;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.org.dto.UserVO;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 演示用轻量登录：校验 BCrypt 密码后由前端保存用户信息。
 * 同时写入 HttpSession 与 Cookie，用于演示 JavaEE Web 组件。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public Result<UserVO> login(@RequestBody AuthService.LoginForm form,
                                HttpServletRequest request,
                                HttpServletResponse response) {
        UserVO user = authService.login(form);

        HttpSession session = request.getSession(true);
        session.setAttribute("loginUserId", user.getId());
        session.setAttribute("loginUserName", user.getName());
        session.setMaxInactiveInterval(8 * 60 * 60);

        Cookie userCookie = new Cookie("meeting_user_id", String.valueOf(user.getId()));
        userCookie.setPath("/");
        userCookie.setHttpOnly(true);
        userCookie.setMaxAge(8 * 60 * 60);
        response.addCookie(userCookie);

        return Result.ok(user);
    }

    /** 从 HttpSession 恢复当前用户；没有会话或会话失效返回 401 */
    @GetMapping("/session")
    public Result<UserVO> session(HttpSession session) {
        Object userId = session.getAttribute("loginUserId");
        if (userId == null) {
            throw new BizException(401, "未登录或会话已过期");
        }
        return Result.ok(authService.currentUser(((Number) userId).longValue()));
    }
}
