package com.zhanshuihua.meeting.ai.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * 启动时幂等补齐“多文件批量生成纪要”所需的表与字段。
 * MySQL 不支持 ADD COLUMN IF NOT EXISTS，这里通过 information_schema 判断后再 ALTER。
 * 初始化失败只告警，不阻塞应用启动（例如账号无 DDL 权限）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchSchemaInitializer {

    private record ColumnDef(String table, String column, String ddl) {
    }

    private static final List<ColumnDef> COLUMNS = List.of(
            new ColumnDef("meeting_file", "content", "LONGTEXT NULL COMMENT '该文件的转写/正文'"),
            new ColumnDef("meeting_file", "content_source", "VARCHAR(16) NULL COMMENT 'ASR/MANUAL'"),
            new ColumnDef("ai_task", "batch_total", "INT NOT NULL DEFAULT 0 COMMENT '批量文件总数'"),
            new ColumnDef("ai_task", "batch_succeeded", "INT NOT NULL DEFAULT 0 COMMENT '成功文件数'"),
            new ColumnDef("ai_task", "batch_failed", "INT NOT NULL DEFAULT 0 COMMENT '失败文件数'"),
            new ColumnDef("ai_task", "current_file", "VARCHAR(255) NULL COMMENT '当前处理文件'"),
            new ColumnDef("ai_task", "asr_cost_ms", "BIGINT NULL COMMENT 'ASR 语音转写阶段耗时(ms)'"),
            new ColumnDef("ai_task", "llm_cost_ms", "BIGINT NULL COMMENT '转待办/纪要整理阶段耗时(ms)'"),
            new ColumnDef("ai_task", "asr_model", "VARCHAR(128) NULL COMMENT '实际执行转写的 ASR 模型'"),
            new ColumnDef("meeting_minutes", "batch_task_no", "VARCHAR(64) NULL COMMENT '批量任务号'"),
            new ColumnDef("meeting_minutes", "source_files", "LONGTEXT NULL COMMENT '来源文件 JSON'"),
            new ColumnDef("meeting_minutes", "conflicts", "LONGTEXT NULL COMMENT '跨文件冲突 JSON'"),
            new ColumnDef("todo_item", "source_file", "VARCHAR(255) NULL COMMENT 'AI 抽取来源文件名'")
    );

    private final DataSource dataSource;

    @Order(10)
    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        try (Connection conn = dataSource.getConnection()) {
            // meeting_file 可能尚未创建（首次启动），先执行幂等建表
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("db/meeting_file.sql"));
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("db/ai_batch.sql"));
            for (ColumnDef def : COLUMNS) {
                ensureColumn(conn, def);
            }
            log.info("批量生成相关表结构已就绪");
        } catch (Exception e) {
            log.warn("批量生成表结构初始化失败，请手动执行 db/migration_batch.sql：{}", e.getMessage());
        }
    }

    private void ensureColumn(Connection conn, ColumnDef def) throws SQLException {
        String sql = "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, def.table());
            ps.setString(2, def.column());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return;
                }
            }
        }
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("ALTER TABLE " + def.table() + " ADD COLUMN " + def.column() + " " + def.ddl());
            log.info("已补充字段 {}.{}", def.table(), def.column());
        }
    }
}
