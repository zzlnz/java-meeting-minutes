-- ============================================================
-- 演示数据：部门 + 成员
-- 演示账号使用统一 BCrypt 初始密码；明文密码不写入仓库
-- 可重复执行（INSERT IGNORE + 固定 id）
-- 与 db/demo_dataset.sql 的组织结构保持一致
-- ============================================================
USE meeting_ai;

-- ---------- 部门 ----------
INSERT IGNORE INTO sys_dept (id, parent_id, name, leader_id, sort_order, status) VALUES
(1, 0, '总经办',     NULL, 1, 1),
(2, 0, '研发中心',   NULL, 2, 1),
(3, 2, '产品部',     NULL, 1, 1),
(4, 2, '后端组',     NULL, 2, 1),
(5, 2, '测试组',     NULL, 3, 1),
(6, 0, '市场中心',   NULL, 3, 1),
(7, 0, '运营中心',   NULL, 4, 1),
(8, 0, '客户成功部', NULL, 5, 1),
(9, 0, '综合管理部', NULL, 6, 1);

-- ---------- 成员 ----------
INSERT IGNORE INTO sys_user (id, dept_id, name, account, password, role, email, status) VALUES
(1, 1, '陈志强', 'chen',     '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'ADMIN',    'chen@demo.com',     1),
(2, 7, '张三',   'zhangsan', '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'MANAGER',  'zhangsan@demo.com', 1),
(3, 4, '李四',   'lisi',     '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'MANAGER',  'lisi@demo.com',     1),
(4, 7, '王五',   'wangwu',   '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'EMPLOYEE', 'wangwu@demo.com',   1),
(5, 6, '赵敏',   'zhaomin',  '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'MANAGER',  'zhaomin@demo.com',  1),
(6, 5, '刘洋',   'liuyang',  '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'EMPLOYEE', 'liuyang@demo.com',  1);

-- ---------- 部门负责人（必须在成员插入之后） ----------
UPDATE sys_dept SET leader_id = 1 WHERE id = 1;  -- 总经办   → 陈志强
UPDATE sys_dept SET leader_id = 3 WHERE id = 2;  -- 研发中心 → 李四
UPDATE sys_dept SET leader_id = 3 WHERE id = 4;  -- 后端组   → 李四
UPDATE sys_dept SET leader_id = 6 WHERE id = 5;  -- 测试组   → 刘洋
UPDATE sys_dept SET leader_id = 5 WHERE id = 6;  -- 市场中心 → 赵敏
UPDATE sys_dept SET leader_id = 2 WHERE id = 7;  -- 运营中心 → 张三
UPDATE sys_dept SET leader_id = 2 WHERE id = 9;  -- 综合管理部 → 张三
