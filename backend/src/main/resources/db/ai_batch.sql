-- 启动时由 BatchSchemaInitializer 执行；与 db/migration_batch.sql 保持一致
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
