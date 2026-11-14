-- ============================================================
-- 会议智记 · 演示数据重置脚本
-- ------------------------------------------------------------
-- 作用：
--   1) 清空全部业务表、关联表、日志表（保留表结构与索引）；
--   2) 保留 sys_dept / sys_user（演示账号继续可登录）；
--   3) 写入 5 场会议、纪要、待办、通知、AI 任务与审计演示数据。
--
-- 执行方式（密码交互输入，不写入仓库）：
--   mysql -umeeting -p meeting_ai < db/demo_dataset.sql
--
-- 执行前建议备份：
--   mysqldump -umeeting -p meeting_ai > backup_$(date +%Y%m%d_%H%M).sql
--
-- 依赖：
--   - 表结构由 db/schema.sql 创建；
--   - 部门与员工由 db/seed.sql 初始化（本脚本不删除）。
--
-- 说明：
--   文件记录引用 backend/uploads 下已有的示例文件；
--   若 uploads 已清理，文件卡片仍可展示，但“解析”会提示重新上传。
-- ============================================================

USE meeting_ai;

SET NAMES utf8mb4;

-- ============================================================
-- 第一部分：清空业务数据
-- 顺序：日志 → AI → 通知 → 待办 → 纪要 → 文件 → 参会人 → 会议
-- 不做 TRUNCATE，避免需要 DROP 权限；DELETE 后重置自增。
-- ============================================================

SET FOREIGN_KEY_CHECKS = 0;

DELETE FROM operation_log;
DELETE FROM ai_call_log;
DELETE FROM ai_artifact;
DELETE FROM ai_task;
DELETE FROM notify_message;
DELETE FROM todo_item;
DELETE FROM meeting_minutes;
DELETE FROM meeting_file;
DELETE FROM meeting_participant;
DELETE FROM meeting;

ALTER TABLE operation_log        AUTO_INCREMENT = 1;
ALTER TABLE ai_call_log          AUTO_INCREMENT = 1;
ALTER TABLE ai_artifact          AUTO_INCREMENT = 1;
ALTER TABLE ai_task              AUTO_INCREMENT = 1;
ALTER TABLE notify_message       AUTO_INCREMENT = 1;
ALTER TABLE todo_item            AUTO_INCREMENT = 1;
ALTER TABLE meeting_minutes      AUTO_INCREMENT = 1;
ALTER TABLE meeting_file         AUTO_INCREMENT = 1;
ALTER TABLE meeting_participant  AUTO_INCREMENT = 1;
ALTER TABLE meeting              AUTO_INCREMENT = 1;

SET FOREIGN_KEY_CHECKS = 1;

-- 清空校验：以下 10 行应全部为 0
SELECT 'meeting' AS table_name, COUNT(*) AS row_count FROM meeting
UNION ALL SELECT 'meeting_participant', COUNT(*) FROM meeting_participant
UNION ALL SELECT 'meeting_file', COUNT(*) FROM meeting_file
UNION ALL SELECT 'meeting_minutes', COUNT(*) FROM meeting_minutes
UNION ALL SELECT 'todo_item', COUNT(*) FROM todo_item
UNION ALL SELECT 'notify_message', COUNT(*) FROM notify_message
UNION ALL SELECT 'ai_task', COUNT(*) FROM ai_task
UNION ALL SELECT 'ai_artifact', COUNT(*) FROM ai_artifact
UNION ALL SELECT 'ai_call_log', COUNT(*) FROM ai_call_log
UNION ALL SELECT 'operation_log', COUNT(*) FROM operation_log;

-- ============================================================
-- 第二部分：会议
-- 覆盖状态：PUBLISHED / MINUTES_PENDING / ONGOING / DRAFT / CANCELLED
-- 结束时间只由「结束会议」写入，因此 DRAFT/ONGOING/CANCELLED 为 NULL。
-- ============================================================

INSERT INTO meeting
(id, title, organizer_id, dept_id, start_time, end_time, location, status,
 audio_path, audio_name, audio_size, transcript, transcript_source, created_at, updated_at)
VALUES
(1, '登录模块评审会', 1, 1, '2026-11-10 10:00:00', '2026-11-10 10:40:00', '3F 会议室', 'PUBLISHED',
 NULL, NULL, NULL,
 '今天的会议主要评审登录模块。验证码接口偶发超时，登录失败提示不清晰。决定先修复验证码超时，再补充失败提示文案，本周五前完成回归。张三负责前端联调，李四负责接口文档，王五负责测试用例。',
 'MANUAL', '2026-11-10 09:50:00', '2026-11-10 11:20:00'),

(2, '前端联调周会', 2, 3, '2026-11-13 14:00:00', '2026-11-13 15:00:00', '线上会议', 'MINUTES_PENDING',
 'uploads/228aa36e83d94f94a6debf8ad2b9295a.mp3', '周会录音.mp3', 2828010,
 '前端联调进度同步：登录页和验证码已经联调完成百分之八十，剩下错误提示和跳转逻辑。测试用例按 JWT 方案更新，王五负责补充用例，张三下周一前交付可演示版本。',
 'ASR', '2026-11-13 13:50:00', '2026-11-13 15:05:00'),

(3, '产品需求评审', 5, 6, '2026-11-14 09:30:00', NULL, '5F 小会议室', 'ONGOING',
 NULL, NULL, NULL, NULL, NULL, '2026-11-14 09:20:00', '2026-11-14 09:30:00'),

(4, '季度复盘会', 1, 1, '2026-11-18 14:00:00', NULL, '3F 大会议室', 'DRAFT',
 NULL, NULL, NULL, NULL, NULL, '2026-11-14 10:00:00', '2026-11-14 10:00:00'),

(5, '信息安全培训', 1, 1, '2026-11-12 16:00:00', NULL, '线上会议', 'CANCELLED',
 NULL, NULL, NULL, NULL, NULL, '2026-11-11 17:00:00', '2026-11-12 09:00:00');

-- ============================================================
-- 第三部分：参会人
-- ============================================================

INSERT INTO meeting_participant (meeting_id, user_id, attend_type, created_at) VALUES
(1, 1, 'REQUIRED', '2026-11-10 09:50:00'),
(1, 2, 'REQUIRED', '2026-11-10 09:50:00'),
(1, 3, 'REQUIRED', '2026-11-10 09:50:00'),
(1, 4, 'OPTIONAL', '2026-11-10 09:50:00'),

(2, 1, 'REQUIRED', '2026-11-13 13:50:00'),
(2, 2, 'REQUIRED', '2026-11-13 13:50:00'),
(2, 4, 'REQUIRED', '2026-11-13 13:50:00'),

(3, 5, 'REQUIRED', '2026-11-14 09:20:00'),
(3, 1, 'REQUIRED', '2026-11-14 09:20:00'),
(3, 2, 'OPTIONAL', '2026-11-14 09:20:00'),

(4, 1, 'REQUIRED', '2026-11-14 10:00:00'),
(4, 2, 'REQUIRED', '2026-11-14 10:00:00'),
(4, 3, 'REQUIRED', '2026-11-14 10:00:00'),
(4, 4, 'REQUIRED', '2026-11-14 10:00:00'),
(4, 5, 'REQUIRED', '2026-11-14 10:00:00'),
(4, 6, 'OPTIONAL', '2026-11-14 10:00:00'),

(5, 1, 'REQUIRED', '2026-11-11 17:00:00'),
(5, 2, 'REQUIRED', '2026-11-11 17:00:00');

-- ============================================================
-- 第四部分：会议文件
-- 引用 backend/uploads 下真实存在的示例文件，便于演示“解析”按钮。
-- ============================================================

INSERT INTO meeting_file
(id, meeting_id, original_name, stored_name, file_path, file_size, file_ext,
 category, tags, parse_status, task_no, error_msg, uploaded_by, created_at, updated_at)
VALUES
(1, 1, '登录模块评审记录.txt', '662fd9e2cb2840cb814a2f2a56cdfa21.txt',
 'uploads/662fd9e2cb2840cb814a2f2a56cdfa21.txt', 155, 'txt',
 'TEXT', '评审,登录', 'SUCCESS', 'demo-task-001', NULL, 1,
 '2026-11-10 10:45:00', '2026-11-10 10:50:00'),

(2, 2, '周会录音.mp3', '228aa36e83d94f94a6debf8ad2b9295a.mp3',
 'uploads/228aa36e83d94f94a6debf8ad2b9295a.mp3', 2828010, 'mp3',
 'AUDIO', '周会,录音', 'SUCCESS', 'demo-task-002', NULL, 2,
 '2026-11-13 15:02:00', '2026-11-13 15:05:00');

-- ============================================================
-- 第五部分：会议纪要（版本化）
-- 会议 1：手动纪要 v1，已发布，只读；
-- 会议 2：AI 纪要 v1，草稿待确认。
-- topics / decisions 为 JSON 字符串。
-- ============================================================

INSERT INTO meeting_minutes
(id, meeting_id, version, summary, topics, decisions, source, confirm_status,
 created_by, published_by, published_at, created_at, updated_at)
VALUES
(1, 1, 1,
 '会议评审登录模块当前进展：验证码接口偶发超时，登录失败提示不清晰。结论是先修复验证码超时，再补充失败提示文案，并在本周五前完成回归。',
 '[{"title":"验证码接口稳定性","conclusion":"先修复超时，再补充失败提示"},{"title":"登录失败提示","conclusion":"统一文案并覆盖常见错误码"}]',
 '[{"content":"本周五前完成登录失败提示优化","quote":"本周五前补充登录失败提示文案"}]',
 'MANUAL', 'PUBLISHED', 1, 1, '2026-11-10 11:20:00',
 '2026-11-10 11:00:00', '2026-11-10 11:20:00'),

(2, 2, 1,
 '周会同步前端联调进度：登录页与验证码联调完成约 80%，剩余错误提示与跳转逻辑；测试用例按 JWT 方向更新，下周一交付可演示版本。',
 '[{"title":"登录页联调","conclusion":"完成 80%，剩余错误提示与跳转"},{"title":"测试用例","conclusion":"按 JWT 方案更新并补充覆盖"}]',
 '[{"content":"统一使用 JWT 做登录鉴权","quote":"按 JWT 方案更新测试用例"}]',
 'AI', 'DRAFT', 1, NULL, NULL,
 '2026-11-13 15:05:00', '2026-11-13 15:05:00');

-- ============================================================
-- 第六部分：待办
-- 会议 1：4 条已派发，覆盖 已接单 / 已完成 / 待接收 / 已逾期；
-- 会议 2：3 条 AI 草稿，need_review=1、dispatch_status=DRAFT。
-- ============================================================

INSERT INTO todo_item
(id, meeting_id, minutes_id, assignee_id, creator_id, content, detail, due_time, priority,
 status, source, confidence, source_quote, need_review, dispatch_status,
 dispatched_at, dispatcher_id, done_at, created_at, updated_at)
VALUES
(1, 1, 1, 2, 1, '完成登录页与验证码接口联调', '覆盖验证码超时与重试场景', '2026-11-14 18:00:00', 'HIGH',
 'ACCEPTED', 'MANUAL', NULL, NULL, 0, 'DISPATCHED',
 '2026-11-10 11:00:00', 1, NULL, '2026-11-10 10:45:00', '2026-11-11 09:00:00'),

(2, 1, 1, 3, 1, '补齐登录模块接口文档', '补充失败码与示例请求', '2026-11-12 18:00:00', 'NORMAL',
 'DONE', 'MANUAL', NULL, NULL, 0, 'DISPATCHED',
 '2026-11-10 11:00:00', 1, '2026-11-11 16:30:00', '2026-11-10 10:45:00', '2026-11-11 16:30:00'),

(3, 1, 1, 4, 1, '更新登录失败提示测试用例', '覆盖账号不存在、密码错误、验证码过期', '2026-11-16 18:00:00', 'NORMAL',
 'PENDING', 'MANUAL', NULL, NULL, 0, 'DISPATCHED',
 '2026-11-10 11:00:00', 1, NULL, '2026-11-10 10:45:00', '2026-11-10 11:00:00'),

(4, 1, 1, 6, 1, '补充验证码超时的回归用例', '与王五的用例合并到同一测试集', '2026-11-13 18:00:00', 'LOW',
 'OVERDUE', 'MANUAL', NULL, NULL, 0, 'DISPATCHED',
 '2026-11-10 11:00:00', 1, NULL, '2026-11-10 10:45:00', '2026-11-14 09:00:00'),

(5, 2, 2, 2, 2, '完成前端联调并交付可演示版本', '包含验证码与错误提示', '2026-11-17 18:00:00', 'HIGH',
 'PENDING', 'AI', 0.92, '张三下周一前交付可演示版本', 1, 'DRAFT',
 NULL, NULL, NULL, '2026-11-13 15:05:00', '2026-11-13 15:05:00'),

(6, 2, 2, 4, 2, '按 JWT 方向更新测试用例', '覆盖 token 缺失、过期、伪造', '2026-11-18 18:00:00', 'NORMAL',
 'PENDING', 'AI', 0.88, '测试用例按 JWT 方案更新', 1, 'DRAFT',
 NULL, NULL, NULL, '2026-11-13 15:05:00', '2026-11-13 15:05:00'),

(7, 2, 2, NULL, 2, '补充登录失败提示文案', '等待确认负责人', '2026-11-17 18:00:00', 'NORMAL',
 'PENDING', 'AI', 0.75, '剩下错误提示和跳转逻辑', 1, 'DRAFT',
 NULL, NULL, NULL, '2026-11-13 15:05:00', '2026-11-13 15:05:00');

-- ============================================================
-- 第七部分：站内信
-- 幂等键 user_id + type + biz_id 在演示数据中保持唯一。
-- ============================================================

INSERT INTO notify_message
(user_id, type, title, content, biz_type, biz_id, read_flag, read_at, created_at)
VALUES
(2, 'MINUTES_PUBLISHED', '纪要与待办已发布', '会议纪要 #1 已发布，请查看待办', 'MINUTES', 1, 1, '2026-11-10 11:30:00', '2026-11-10 11:20:00'),
(3, 'MINUTES_PUBLISHED', '纪要与待办已发布', '会议纪要 #1 已发布，请查看待办', 'MINUTES', 1, 1, '2026-11-10 11:35:00', '2026-11-10 11:20:00'),
(4, 'MINUTES_PUBLISHED', '纪要与待办已发布', '会议纪要 #1 已发布，请查看待办', 'MINUTES', 1, 0, NULL, '2026-11-10 11:20:00'),

(2, 'TODO_ASSIGNED', '新待办：完成登录页与验证码接口联调', '截止时间：2026-11-14 18:00', 'TODO', 1, 1, '2026-11-10 11:05:00', '2026-11-10 11:00:00'),
(3, 'TODO_ASSIGNED', '新待办：补齐登录模块接口文档', '截止时间：2026-11-12 18:00', 'TODO', 2, 1, '2026-11-10 11:06:00', '2026-11-10 11:00:00'),
(4, 'TODO_ASSIGNED', '新待办：更新登录失败提示测试用例', '截止时间：2026-11-16 18:00', 'TODO', 3, 0, NULL, '2026-11-10 11:00:00'),
(6, 'TODO_OVERDUE', '待办已逾期：补充验证码超时的回归用例', '截止时间：2026-11-13 18:00', 'TODO', 4, 0, NULL, '2026-11-14 09:00:00');

-- ============================================================
-- 第八部分：AI 任务与中间产物
-- 两条 SUCCESS 任务，分别对应会议 1、2 的文件解析历史。
-- ============================================================

INSERT INTO ai_task
(id, task_no, biz_type, biz_id, status, stage, progress, error_msg, model,
 transcript_hash, cost_ms, retry_count, created_at, started_at, finished_at, updated_at)
VALUES
(1, 'demo-task-001', 'MEETING_MINUTES', 1, 'SUCCESS', 'DONE', 100, NULL, 'qwen3.5:9b',
 NULL, 11320, 0, '2026-11-10 10:45:00', '2026-11-10 10:45:05', '2026-11-10 10:45:16', '2026-11-10 10:45:16'),

(2, 'demo-task-002', 'MEETING_MINUTES', 2, 'SUCCESS', 'DONE', 100, NULL, 'qwen3.5:9b',
 NULL, 26480, 0, '2026-11-13 15:02:00', '2026-11-13 15:02:03', '2026-11-13 15:02:29', '2026-11-13 15:02:29');

INSERT INTO ai_artifact (task_id, stage, payload, created_at) VALUES
(1, 'TRANSCRIBE', '本次会议评审登录模块，验证码接口偶发超时。', '2026-11-10 10:45:06'),
(1, 'NORMALIZE', '{"summary":"会议评审登录模块当前进展","topics":2,"decisions":1,"todos":4}', '2026-11-10 10:45:15'),
(2, 'RESULT', '{"minutesId":2,"todoCount":3,"chunks":1}', '2026-11-13 15:02:28');

INSERT INTO ai_call_log
(task_id, stage, model, prompt, response, latency_ms, token_in, token_out, success, created_at)
VALUES
(1, 'EXTRACT', 'qwen3.5:9b', '请从会议记录中抽取议题、决策和待办，输出 JSON。',
 '{"summary":"会议评审登录模块当前进展","topics":[{"title":"验证码接口稳定性"}],"decisions":[{"content":"本周五前完成登录失败提示优化"}],"todos":[{"content":"完成登录页与验证码接口联调"}]}',
 3200, 860, 420, 1, '2026-11-10 10:45:10'),
(2, 'EXTRACT', 'qwen3.5:9b', '请从转写文本中抽取议题、决策和待办，输出 JSON。',
 '{"summary":"周会同步前端联调进度","topics":[{"title":"登录页联调"}],"decisions":[{"content":"统一使用 JWT 做登录鉴权"}],"todos":[{"content":"完成前端联调并交付可演示版本"}]}',
 5100, 1240, 560, 1, '2026-11-13 15:02:20');

-- ============================================================
-- 第九部分：操作审计
-- ============================================================

INSERT INTO operation_log (user_id, module, action, biz_id, detail, created_at) VALUES
(1, 'MEETING', 'CREATE', 1, '创建会议：登录模块评审会', '2026-11-10 09:50:00'),
(1, 'MINUTES', 'PUBLISH', 1, '发布会议纪要 v1', '2026-11-10 11:20:00'),
(1, 'TODO', 'DISPATCH', 1, '派发给用户 2', '2026-11-10 11:00:00'),
(1, 'TODO', 'DISPATCH', 2, '派发给用户 3', '2026-11-10 11:00:00'),
(1, 'TODO', 'DISPATCH', 3, '派发给用户 4', '2026-11-10 11:00:00'),
(2, 'MINUTES', 'AI_CREATE', 2, 'AI 生成纪要草稿与 3 条待办', '2026-11-13 15:05:00');

-- ============================================================
-- 第十部分：落库校验
-- 预期：meeting=5、participant=18、file=2、minutes=2、todo=7、
--       notify=7、ai_task=2、ai_artifact=3、ai_call_log=2、operation_log=6
-- ============================================================

SELECT 'meeting' AS table_name, COUNT(*) AS row_count FROM meeting
UNION ALL SELECT 'meeting_participant', COUNT(*) FROM meeting_participant
UNION ALL SELECT 'meeting_file', COUNT(*) FROM meeting_file
UNION ALL SELECT 'meeting_minutes', COUNT(*) FROM meeting_minutes
UNION ALL SELECT 'todo_item', COUNT(*) FROM todo_item
UNION ALL SELECT 'notify_message', COUNT(*) FROM notify_message
UNION ALL SELECT 'ai_task', COUNT(*) FROM ai_task
UNION ALL SELECT 'ai_artifact', COUNT(*) FROM ai_artifact
UNION ALL SELECT 'ai_call_log', COUNT(*) FROM ai_call_log
UNION ALL SELECT 'operation_log', COUNT(*) FROM operation_log;
