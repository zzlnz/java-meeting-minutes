-- ============================================================
-- 多文件批量生成纪要：一次性迁移脚本
-- 适用：已有 meeting_ai 库；新建库直接执行 db/schema.sql 即可
-- ============================================================
USE meeting_ai;

ALTER TABLE meeting_file
  ADD COLUMN content        LONGTEXT    NULL COMMENT '该文件的转写/正文，预览与批量生成使用',
  ADD COLUMN content_source VARCHAR(16) NULL COMMENT 'ASR/MANUAL';

ALTER TABLE ai_task
  ADD COLUMN batch_total     INT          NOT NULL DEFAULT 0 COMMENT '批量文件总数，0=单文件任务',
  ADD COLUMN batch_succeeded INT          NOT NULL DEFAULT 0 COMMENT '批量成功文件数',
  ADD COLUMN batch_failed    INT          NOT NULL DEFAULT 0 COMMENT '批量失败文件数',
  ADD COLUMN current_file    VARCHAR(255) NULL COMMENT '当前处理文件';

ALTER TABLE meeting_minutes
  ADD COLUMN batch_task_no VARCHAR(64) NULL COMMENT '批量生成任务号',
  ADD COLUMN source_files  LONGTEXT    NULL COMMENT '来源文件 JSON 数组（含成功/失败）',
  ADD COLUMN conflicts     LONGTEXT    NULL COMMENT '跨文件冲突 JSON 数组';

CREATE TABLE IF NOT EXISTS ai_batch_item (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  batch_task_no  VARCHAR(64)  NOT NULL COMMENT '批次任务号',
  file_id        BIGINT       NOT NULL COMMENT 'meeting_file.id',
  file_name      VARCHAR(255) NOT NULL,
  category       VARCHAR(16)  NOT NULL COMMENT 'AUDIO/TEXT',
  status         VARCHAR(16)  NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED/TRANSCRIBING/EXTRACTING/SUCCESS/FAILED',
  stage          VARCHAR(24)  NULL,
  progress       INT          NOT NULL DEFAULT 0,
  error_msg      VARCHAR(500) NULL,
  extract_json   LONGTEXT     NULL COMMENT '该文件的结构化抽取结果',
  created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_batch_file (batch_task_no, file_id),
  KEY idx_batch (batch_task_no),
  KEY idx_file (file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI批量任务明细';
