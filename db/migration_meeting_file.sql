-- ------------------------------------------------------------
-- 会议文件（录音/文字稿）多文件管理
-- 执行：mysql -u... meeting_ai < db/migration_meeting_file.sql
-- 幂等：重复执行不会报错
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS meeting_file (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  meeting_id   BIGINT       NOT NULL                 COMMENT '所属会议',
  original_name VARCHAR(255) NOT NULL                COMMENT '原始文件名',
  stored_name  VARCHAR(255) NOT NULL                 COMMENT '磁盘存储名',
  file_path    VARCHAR(255) NOT NULL                 COMMENT '相对路径，如 uploads/xxx.mp3',
  file_size    BIGINT       NOT NULL DEFAULT 0       COMMENT '字节',
  file_ext     VARCHAR(16)  NOT NULL                 COMMENT '扩展名，小写',
  category     VARCHAR(16)  NOT NULL DEFAULT 'AUDIO' COMMENT 'AUDIO/TEXT',
  tags         VARCHAR(255) NULL                     COMMENT '逗号分隔标签，如 周会,录音',
  parse_status VARCHAR(16)  NOT NULL DEFAULT 'UPLOADED' COMMENT 'UPLOADED/PARSING/SUCCESS/FAILED',
  task_no      VARCHAR(64)  NULL                     COMMENT '最近一次 AI 任务号',
  error_msg    VARCHAR(500) NULL                     COMMENT '解析失败原因',
  uploaded_by  BIGINT       NULL                     COMMENT '上传人 user_id',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_meeting (meeting_id),
  KEY idx_category (category),
  KEY idx_parse_status (parse_status),
  KEY idx_task_no (task_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会议文件';
