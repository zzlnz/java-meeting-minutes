-- 待办派发状态迁移（已有库执行一次）
ALTER TABLE todo_item
  ADD COLUMN dispatch_status VARCHAR(16) NOT NULL DEFAULT 'DISPATCHED' COMMENT 'DRAFT=待确认/DISPATCHED=已派发' AFTER need_review,
  ADD COLUMN dispatched_at DATETIME NULL COMMENT '派发时间' AFTER dispatch_status,
  ADD COLUMN dispatcher_id BIGINT NULL COMMENT '实际派发人' AFTER dispatched_at;

-- 历史上 AI 生成且仍标记待确认的，归为草稿
UPDATE todo_item SET dispatch_status = 'DRAFT' WHERE need_review = 1;

-- 已派发的旧数据补一个派发时间，便于前端展示
UPDATE todo_item SET dispatched_at = created_at
WHERE dispatch_status = 'DISPATCHED' AND dispatched_at IS NULL;

CREATE INDEX idx_dispatch_status ON todo_item (dispatch_status, status);
