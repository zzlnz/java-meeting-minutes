package com.zhanshuihua.meeting.common.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 服务端页面跳转演示：
 * - redirect：浏览器地址栏会变化，适合登录后跳转、旧链接迁移；
 * - forward：服务端内部转发，地址栏不变。
 * 现有业务接口仍然统一返回 Result<T> JSON，由前端 hash 路由渲染页面。
 */
@Controller
public class PageController {

    @GetMapping("/")
    public String home() {
        return "redirect:/index.html";
    }

    @GetMapping("/entry")
    public String entry() {
        return "forward:/index.html";
    }

    @GetMapping("/legacy/meeting/{id}")
    public String legacyMeeting(@PathVariable Long id) {
        return "redirect:/app.html#meeting/" + id;
    }
}
