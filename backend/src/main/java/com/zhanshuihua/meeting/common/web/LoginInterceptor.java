package com.zhanshuihua.meeting.common.web;

import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * 演示级登录拦截器：
 * - 拦截 /api/** 的写操作（POST/PUT/DELETE/PATCH）；
 * - 身份优先取 HttpSession，其次取 operatorId / userId / creatorId / uploadedBy 参数或请求头；
 * - 缺少身份返回 400（与 Controller 的必传参数校验一致），身份不存在或已停用返回 401。
 *
 * 说明：本拦截器用于课程组件的真实演示，生产环境应改为 Token/Session 统一鉴权，
 * 不能依赖前端传入的用户 id。
 */
@Component
@RequiredArgsConstructor
public class LoginInterceptor implements HandlerInterceptor {

    private final SysUserMapper userMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (!isWriteMethod(request.getMethod())) {
            return true;
        }

        Long userId = resolveUserId(request);
        if (userId == null) {
            writeJson(response, 400, "缺少操作人身份，请先登录");
            return false;
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            writeJson(response, 401, "操作人不存在或会话已失效");
            return false;
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            writeJson(response, 401, "账号已停用");
            return false;
        }
        request.setAttribute("currentUserId", userId);
        return true;
    }

    private boolean isWriteMethod(String method) {
        return "POST".equalsIgnoreCase(method)
                || "PUT".equalsIgnoreCase(method)
                || "DELETE".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method);
    }

    private Long resolveUserId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute("loginUserId") instanceof Number sessionUserId) {
            return sessionUserId.longValue();
        }
        for (String name : new String[]{"operatorId", "userId", "creatorId", "uploadedBy", "organizerId"}) {
            Long fromParam = parseLong(request.getParameter(name));
            if (fromParam != null) {
                return fromParam;
            }
        }
        return parseLong(request.getHeader("X-Operator-Id"));
    }

    private Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void writeJson(HttpServletResponse response, int status, String message) throws Exception {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + status + ",\"message\":\"" + message + "\"}");
    }
}
