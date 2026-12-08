package com.zhanshuihua.meeting.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 轻量结构升级：为已有数据库补齐新增列，幂等，失败只告警不阻塞启动。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchemaUpgradeInitializer {

    private final JdbcTemplate jdbc;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        addColumn("meeting", "template_type", "VARCHAR(24) NOT NULL DEFAULT 'GENERAL'");
        addColumn("meeting", "transcript_model", "VARCHAR(128) NULL COMMENT '转写全文使用的 ASR 模型'");
        addColumn("meeting_file", "transcript_segments", "LONGTEXT NULL");
        addColumn("meeting_file", "asr_model", "VARCHAR(128) NULL COMMENT '该文件转写使用的 ASR 模型'");
        addColumn("meeting_file", "content_hash", "VARCHAR(64) NULL COMMENT '文件内容指纹 SHA-256'");
        addColumn("meeting_minutes", "gaps", "LONGTEXT NULL COMMENT '分块抽取缺口 JSON 数组'");
        log.info("增量表结构检查完成");
    }

    private void addColumn(String table, String column, String ddl) {
        try {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    Integer.class, table, column);
            if (count != null && count == 0) {
                jdbc.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + ddl);
                log.info("已补充列 {}.{}", table, column);
            }
        } catch (Exception e) {
            log.warn("补充列 {}.{} 失败，请手动执行 DDL：{}", table, column, e.getMessage());
        }
    }
}
