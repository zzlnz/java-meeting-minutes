package com.zhanshuihua.meeting.file.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * 启动时自检 meeting_file 表。
 * 使用 IF NOT EXISTS，幂等；建表失败只告警，不阻塞应用启动（例如账号无 DDL 权限）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MeetingFileSchemaInitializer {

    private final DataSource dataSource;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        try (Connection conn = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("db/meeting_file.sql"));
            log.info("meeting_file 表已就绪");
        } catch (Exception e) {
            log.warn("meeting_file 表初始化失败，请手动执行 db/migration_meeting_file.sql：{}", e.getMessage());
        }
    }
}
