-- ============================================================
-- 企业级智能会议纪要与待办生成系统
-- 数据库: meeting_ai  |  MySQL 8.4  |  utf8mb4
-- 说明: 10 张核心业务/支撑表 + 3 张工程支撑表（含 ai_batch_item）
-- ============================================================

CREATE DATABASE IF NOT EXISTS meeting_ai
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

-- 数据库账号单独创建，避免把本地密码写进仓库：
--   复制 db/create_user.example.sql 为 db/create_user.local.sql
--   替换 <LOCAL_DB_PASSWORD> 后执行

USE meeting_ai;

-- ------------------------------------------------------------
-- 1. 部门（树形，parent_id=0 为根）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_dept (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  parent_id   BIGINT       NOT NULL DEFAULT 0      COMMENT '上级部门，0=根',
  name        VARCHAR(64)  NOT NULL                COMMENT '部门名称',
  leader_id   BIGINT       NULL                    COMMENT '负责人 user_id',
  sort_order  INT          NOT NULL DEFAULT 0      COMMENT '同级排序',
  status      TINYINT      NOT NULL DEFAULT 1      COMMENT '1启用 0停用',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='部门';

-- ------------------------------------------------------------
-- 2. 员工
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  dept_id     BIGINT       NULL                    COMMENT '所属部门',
  name        VARCHAR(32)  NOT NULL                COMMENT '姓名（转写人名对齐用）',
  account     VARCHAR(64)  NOT NULL                COMMENT '登录账号',
  password    VARCHAR(128) NOT NULL                COMMENT 'BCrypt 密文',
  role        VARCHAR(16)  NOT NULL DEFAULT 'EMPLOYEE' COMMENT 'ADMIN/MANAGER/EMPLOYEE',
  email       VARCHAR(128) NULL                    COMMENT '邮箱（通知推送备用）',
  status      TINYINT      NOT NULL DEFAULT 1      COMMENT '1在职 0离职',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_account (account),
  KEY idx_dept (dept_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='员工';

-- ------------------------------------------------------------
-- 3. 会议
--    status: DRAFT/ONGOING/FINISHED/MINUTES_PENDING/PUBLISHED/CANCELLED
--    audio_path 允许为空 —— 没录音也要能建会、手动写纪要（业务底座）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS meeting (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  title             VARCHAR(128) NOT NULL,
  organizer_id      BIGINT       NOT NULL             COMMENT '发起人',
  dept_id           BIGINT       NULL                 COMMENT '归属部门',
  start_time        DATETIME     NOT NULL,
  end_time          DATETIME     NULL,
  location          VARCHAR(128) NULL,
  status            VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
  template_type     VARCHAR(24)  NOT NULL DEFAULT 'GENERAL' COMMENT 'GENERAL/REVIEW/WEEKLY/ONE_ON_ONE/RETRO',
  audio_path        VARCHAR(255) NULL                 COMMENT '磁盘相对路径',
  audio_name        VARCHAR(255) NULL                 COMMENT '原始文件名',
  audio_size        BIGINT       NULL                 COMMENT '字节',
  transcript        LONGTEXT     NULL                 COMMENT '转写/手录全文',
  transcript_source VARCHAR(16)  NULL                 COMMENT 'ASR/MANUAL',
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_organizer (organizer_id),
  KEY idx_status (status),
  KEY idx_start_time (start_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会议';

-- ------------------------------------------------------------
-- 4.1 会议文件（一场会议可传多个录音/文字稿）
--    category: AUDIO/TEXT
--    parse_status: UPLOADED/QUEUED/TRANSCRIBING/EXTRACTING/SUCCESS/FAILED
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS meeting_file (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  meeting_id    BIGINT       NOT NULL                 COMMENT '所属会议',
  original_name VARCHAR(255) NOT NULL                 COMMENT '原始文件名',
  stored_name   VARCHAR(255) NOT NULL                 COMMENT '磁盘存储名',
  file_path     VARCHAR(255) NOT NULL                 COMMENT '相对路径，如 uploads/xxx.mp3',
  file_size     BIGINT       NOT NULL DEFAULT 0       COMMENT '字节',
  file_ext      VARCHAR(16)  NOT NULL                 COMMENT '扩展名，小写',
  category      VARCHAR(16)  NOT NULL DEFAULT 'AUDIO' COMMENT 'AUDIO/TEXT',
  tags          VARCHAR(255) NULL                     COMMENT '逗号分隔标签',
  parse_status  VARCHAR(16)  NOT NULL DEFAULT 'UPLOADED' COMMENT 'UPLOADED/QUEUED/TRANSCRIBING/EXTRACTING/SUCCESS/FAILED',
  task_no       VARCHAR(64)  NULL                     COMMENT '最近一次 AI 任务号',
  error_msg     VARCHAR(500) NULL                     COMMENT '解析失败原因',
  content       LONGTEXT     NULL                     COMMENT '该文件的转写/正文，预览与批量生成使用',
  transcript_segments LONGTEXT NULL                    COMMENT 'ASR 分句时间戳 JSON，用于录音联动',
  content_source VARCHAR(16) NULL                     COMMENT 'ASR/MANUAL',
  uploaded_by   BIGINT       NULL                     COMMENT '上传人 user_id',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_meeting (meeting_id),
  KEY idx_category (category),
  KEY idx_parse_status (parse_status),
  KEY idx_task_no (task_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会议文件';

-- ------------------------------------------------------------
-- 4. 参会人
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS meeting_participant (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  meeting_id  BIGINT      NOT NULL,
  user_id     BIGINT      NOT NULL,
  attend_type VARCHAR(16) NOT NULL DEFAULT 'REQUIRED' COMMENT 'REQUIRED/OPTIONAL',
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_meeting_user (meeting_id, user_id),
  KEY idx_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='参会人';

-- ------------------------------------------------------------
-- 5. 纪要（带版本）
--    source: MANUAL/AI    confirm_status: DRAFT/REVIEWING/PUBLISHED
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS meeting_minutes (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  meeting_id     BIGINT       NOT NULL,
  version        INT          NOT NULL DEFAULT 1,
  summary        TEXT         NULL                  COMMENT '摘要（2000字内）',
  topics         LONGTEXT     NULL                  COMMENT '议题+结论 JSON 数组',
  decisions      LONGTEXT     NULL                  COMMENT '决策点 JSON 数组',
  source         VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL/AI',
  confirm_status VARCHAR(16)  NOT NULL DEFAULT 'DRAFT',
  batch_task_no  VARCHAR(64)  NULL                  COMMENT '批量生成任务号',
  source_files   LONGTEXT     NULL                  COMMENT '来源文件 JSON 数组（含成功/失败）',
  conflicts      LONGTEXT     NULL                  COMMENT '跨文件冲突 JSON 数组',
  gaps           LONGTEXT     NULL                  COMMENT '分块抽取缺口 JSON 数组（chunkIndex/total/errorMsg）',
  created_by     BIGINT       NULL,
  published_by   BIGINT       NULL,
  published_at   DATETIME     NULL,
  created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_meeting_version (meeting_id, version),
  KEY idx_status (confirm_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会议纪要';

-- ------------------------------------------------------------
-- 6. 待办
--    status: PENDING/ACCEPTED/DOING/DONE/OVERDUE/CANCELLED
--    source: MANUAL/AI    confidence: AI 置信度 0~1
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS todo_item (
  id            BIGINT        NOT NULL AUTO_INCREMENT,
  meeting_id    BIGINT        NULL,
  minutes_id    BIGINT        NULL,
  assignee_id   BIGINT        NULL                 COMMENT '负责人，NULL=待指派',
  creator_id    BIGINT        NULL                 COMMENT '派发人',
  content       VARCHAR(500)  NOT NULL             COMMENT '待办内容',
  detail        TEXT          NULL,
  due_time      DATETIME      NULL                 COMMENT '截止时间，NULL=待定',
  priority      VARCHAR(10)   NOT NULL DEFAULT 'NORMAL' COMMENT 'HIGH/NORMAL/LOW',
  status        VARCHAR(16)   NOT NULL DEFAULT 'PENDING',
  source        VARCHAR(16)   NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL/AI',
  confidence    DECIMAL(3,2)  NULL,
  source_quote  VARCHAR(500)  NULL                 COMMENT '原文依据',
  need_review   TINYINT       NOT NULL DEFAULT 0   COMMENT '1=需人工确认',
  dispatch_status VARCHAR(16) NOT NULL DEFAULT 'DISPATCHED' COMMENT 'DRAFT=待确认/DISPATCHED=已派发',
  dispatched_at DATETIME      NULL                 COMMENT '派发时间',
  dispatcher_id BIGINT        NULL                 COMMENT '实际派发人',
  done_at       DATETIME      NULL,
  created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_assignee_status (assignee_id, status),
  KEY idx_dispatch_status (dispatch_status, status),
  KEY idx_due_time (due_time),
  KEY idx_meeting (meeting_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待办';

-- ------------------------------------------------------------
-- 7. 站内信
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS notify_message (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  user_id    BIGINT       NOT NULL,
  type       VARCHAR(24)  NOT NULL COMMENT 'TODO_ASSIGNED/TODO_OVERDUE/MINUTES_PUBLISHED/MEETING_INVITE',
  title      VARCHAR(128) NOT NULL,
  content    VARCHAR(500) NULL,
  biz_type   VARCHAR(20)  NULL,
  biz_id     BIGINT       NULL,
  read_flag  TINYINT      NOT NULL DEFAULT 0,
  read_at    DATETIME     NULL,
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_type_biz (user_id, type, biz_id),
  KEY idx_user_read (user_id, read_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内信';

-- ------------------------------------------------------------
-- 8. AI 任务（异步状态机，答辩核心）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_task (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  task_no         VARCHAR(64)  NOT NULL COMMENT '对外任务号 UUID',
  biz_type        VARCHAR(20)  NOT NULL DEFAULT 'MEETING_MINUTES',
  biz_id          BIGINT       NOT NULL COMMENT '会议 id',
  status          VARCHAR(24)  NOT NULL DEFAULT 'QUEUED'
                  COMMENT 'QUEUED/TRANSCRIBING/SEGMENTING/EXTRACTING/MERGING/NORMALIZING/SUCCESS/PARTIAL_SUCCESS/FAILED',
  stage           VARCHAR(24)  NULL,
  progress        INT          NOT NULL DEFAULT 0 COMMENT '0~100',
  error_msg       VARCHAR(1000) NULL,
  model           VARCHAR(64)  NULL COMMENT 'qwen3.5:9b',
  transcript_hash VARCHAR(64)  NULL COMMENT '用于结果缓存',
  cost_ms         BIGINT       NULL,
  retry_count     INT          NOT NULL DEFAULT 0,
  batch_total     INT          NOT NULL DEFAULT 0 COMMENT '批量文件总数，0=单文件任务',
  batch_succeeded INT          NOT NULL DEFAULT 0 COMMENT '批量成功文件数',
  batch_failed    INT          NOT NULL DEFAULT 0 COMMENT '批量失败文件数',
  current_file    VARCHAR(255) NULL COMMENT '当前处理文件',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  started_at      DATETIME     NULL,
  finished_at     DATETIME     NULL,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_task_no (task_no),
  KEY idx_biz (biz_type, biz_id),
  KEY idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI任务';

-- ------------------------------------------------------------
-- 8.1 AI 批量任务明细（一个批次任务下每个文件的独立状态与抽取结果）
-- ------------------------------------------------------------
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

-- ------------------------------------------------------------
-- 9. AI 中间产物（支持单步重跑：只重跑归并，不必重新转写）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_artifact (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  task_id    BIGINT      NOT NULL,
  stage      VARCHAR(24) NOT NULL COMMENT 'TRANSCRIBE/SEGMENT/EXTRACT/MERGE/NORMALIZE',
  payload    LONGTEXT    NULL,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_task_stage (task_id, stage)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI中间产物';

-- ------------------------------------------------------------
-- 10. AI 调用日志（可审计、可算准确率、可讲成本）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_call_log (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  task_id     BIGINT      NULL,
  stage       VARCHAR(24) NULL,
  model       VARCHAR(64) NULL,
  prompt      LONGTEXT    NULL,
  response    LONGTEXT    NULL,
  latency_ms  INT         NULL,
  token_in    INT         NULL,
  token_out   INT         NULL,
  success     TINYINT     NOT NULL DEFAULT 1,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_task (task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI调用日志';

-- ------------------------------------------------------------
-- 11. 操作审计日志（谁改了什么，答辩可查）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS operation_log (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  user_id    BIGINT       NULL,
  module     VARCHAR(32)  NOT NULL COMMENT 'DEPT/USER/MEETING/MINUTES/TODO',
  action     VARCHAR(32)  NOT NULL COMMENT 'CREATE/UPDATE/DELETE/DISPATCH/CONFIRM',
  biz_id     BIGINT       NULL,
  detail     VARCHAR(1000) NULL,
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_module_biz (module, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作审计';
