package com.zhanshuihua.meeting.common.web;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ServletContextListener 演示：应用启动 / 停止时输出环境摘要。
 * 通过 @ServletComponentScan 注册，不依赖 Spring 的 @Component。
 */
@WebListener
public class StartupBanner implements ServletContextListener {

    private static final Logger log = LoggerFactory.getLogger(StartupBanner.class);

    @Override
    public void contextInitialized(ServletContextEvent event) {
        log.info("会议智记启动：ServletContext={}，静态资源=/index.html、/app.html，数据库=meeting_ai，AI=本地 Ollama/mlx-whisper",
                event.getServletContext().getContextPath());
    }

    @Override
    public void contextDestroyed(ServletContextEvent event) {
        log.info("会议智记停止：ServletContext 已销毁");
    }
}
