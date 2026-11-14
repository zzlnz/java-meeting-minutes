package com.zhanshuihua.meeting.auth;

import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.org.dto.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 演示用轻量登录：校验 BCrypt 密码后由前端保存用户信息。
 * 没引入完整 Spring Security 会话体系，论文里作为“简化实现”说明。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public Result<UserVO> login(@RequestBody AuthService.LoginForm form) {
        return Result.ok(authService.login(form));
    }
}
