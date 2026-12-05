package com.zhanshuihua.meeting.common.web;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * 原生 @WebServlet 演示：不经过 Spring MVC，直接由 Servlet 容器处理。
 * 访问 GET /legacy/ping 返回固定 JSON，用于证明 JavaEE Servlet 组件可用。
 */
@WebServlet(urlPatterns = "/legacy/ping")
public class LegacyPingServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":0,\"message\":\"legacy servlet ok\",\"sessionId\":\""
                + request.getSession().getId() + "\"}");
    }
}
