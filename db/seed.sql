-- ============================================================
-- 演示数据：部门 + 成员
-- 演示账号使用统一 BCrypt 初始密码；明文密码不写入仓库
-- 可重复执行（INSERT IGNORE + 固定 id）
-- ============================================================
USE meeting_ai;

-- ---------- 部门 ----------
INSERT IGNORE INTO sys_dept (id, parent_id, name, leader_id, sort_order, status) VALUES
(1, 0, '研发中心', NULL, 1, 1),
(2, 1, '技术部',   NULL, 1, 1),
(3, 2, '前端组',   NULL, 1, 1),
(4, 2, '后端组',   NULL, 2, 1),
(5, 1, '质量部',   NULL, 3, 1),
(6, 0, '产品部',   NULL, 2, 1);

-- ---------- 成员 ----------
INSERT IGNORE INTO sys_user (id, dept_id, name, account, password, role, email, status) VALUES
(1, 1, '陈志强', 'chen',     '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'ADMIN',    'chen@demo.com',     1),
(2, 3, '张三',   'zhangsan', '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'MANAGER',  'zhangsan@demo.com', 1),
(3, 4, '李四',   'lisi',     '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'MANAGER',  'lisi@demo.com',     1),
(4, 5, '王五',   'wangwu',   '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'EMPLOYEE', 'wangwu@demo.com',   1),
(5, 6, '赵敏',   'zhaomin',  '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'MANAGER',  'zhaomin@demo.com',  1),
(6, 4, '刘洋',   'liuyang',  '$2a$10$tfJ2FzmgHj1m2.QB5m8QfewNTiNKpF3d56yy96b0jMBhC7hB6F3zO', 'EMPLOYEE', 'liuyang@demo.com',  1);

-- ---------- 部门负责人（必须在成员插入之后） ----------
UPDATE sys_dept SET leader_id = 1 WHERE id = 1;  -- 研发中心 → 陈志强
UPDATE sys_dept SET leader_id = 1 WHERE id = 2;  -- 技术部   → 陈志强
UPDATE sys_dept SET leader_id = 2 WHERE id = 3;  -- 前端组   → 张三
UPDATE sys_dept SET leader_id = 3 WHERE id = 4;  -- 后端组   → 李四
UPDATE sys_dept SET leader_id = 4 WHERE id = 5;  -- 质量部   → 王五
UPDATE sys_dept SET leader_id = 5 WHERE id = 6;  -- 产品部   → 赵敏
