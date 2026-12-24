# 待办派发工作流：从 AI/手动草稿到指定员工

> 对应后端：`backend/src/main/java/com/zhanshuihua/meeting/todo/`
> 对应前端：`frontend/src/pages/TodosPage.tsx`、`frontend/src/components/meeting-detail/MeetingTodosSection.tsx`
> 手动来源：`MinutesForm.todos` → `source=MANUAL`、`dispatch_status=DRAFT`，与 AI 待办走同一确认闸门

## 1. 为什么要把「派发状态」和「执行状态」拆开

将待办拆成两个独立维度后，可以清晰区分“待人工确认的草稿”和“已派发给负责人的任务”：

| 维度 | 字段 | 取值 | 回答的问题 |
|---|---|---|---|
| 派发状态 | `dispatch_status` | `DRAFT` / `DISPATCHED` | 这条任务有没有经过人工确认、有没有通知负责人 |
| 执行状态 | `status` | `PENDING` / `ACCEPTED` / `DOING` / `DONE` / `OVERDUE` / `CANCELLED` | 负责人接到后做到哪一步 |
| 派发痕迹 | `dispatched_at` | 时间 | 什么时候派出去的 |
| 派发人 | `dispatcher_id` | 员工 id | 谁确认的，便于审计和追责 |

`DRAFT` 表示“AI 或手工创建了草稿，但还没走人工确认闸门”。只有进入 `DISPATCHED` 才会给负责人发 `TODO_ASSIGNED` 站内信。

## 2. 完整状态机

```mermaid
stateDiagram-v2
    [*] --> DRAFT: AI 生成 / 手工存草稿
    DRAFT --> DISPATCHED: 创建人/管理员确认派发 / 批量确认
    DRAFT --> CANCELLED: 忽略草稿
    DISPATCHED --> PENDING: 派发时重置执行状态
    PENDING --> ACCEPTED: 负责人接单
    ACCEPTED --> DOING: 负责人开始
    DOING --> DONE: 负责人完成
    PENDING --> OVERDUE: 定时扫描
    ACCEPTED --> OVERDUE: 定时扫描
    DOING --> OVERDUE: 定时扫描
    OVERDUE --> DONE: 负责人完成
    PENDING --> CANCELLED: 负责人/管理员/创建人/派发人取消
    ACCEPTED --> CANCELLED: 负责人/管理员/创建人/派发人取消
    DOING --> CANCELLED: 负责人/管理员/创建人/派发人取消
    DONE --> [*]
    CANCELLED --> [*]
```

关键约束：

- `dispatch` 只允许 `DRAFT`；重复派发返回 `409`，提示如需换人请使用改派。
- `dispatch` / `dispatch-batch` 只有**待办创建人（`creatorId`）或 `ADMIN`** 能操作。
- `ACCEPTED` / `DOING` / `DONE` 只有 `assignee_id` 本人能操作；经理不能替员工接单/开始/完成。
- 改派限 `ADMIN`、创建人或派发人；取消允许负责人本人、`ADMIN`、创建人或派发人。
- `scanOverdue` 只扫 `DISPATCHED`，草稿不会自动变逾期。

## 3. 数据模型与迁移

`todo_item` 相关字段：

```sql
dispatch_status VARCHAR(16) NOT NULL DEFAULT 'DISPATCHED',
dispatched_at   DATETIME NULL,
dispatcher_id   BIGINT NULL
```

索引：`idx_dispatch_status (dispatch_status, status)`。新库直接执行 `db/schema.sql`；旧库迁移可参考 `db/migration_dispatch.sql`。

## 4. 「分配给指定员工」的实现路径

分三层：AI 只负责“建议”，人负责“确认”，后端事务落库与通知。

### 4.1 AI 侧：人名对齐 + 反臆造

`backend/src/main/java/com/zhanshuihua/meeting/ai/pipeline/AssigneeResolver.java` 的核心规则：

1. 模型输出的姓名先清洗“老师/同学/经理”等常见称谓后缀；
2. 必须在参会人白名单内；
3. `quote` 原文依据里出现该姓名 → 直接采信；
4. `quote` 未出现但整篇转写中出现 → 采信并标记建议复核；
5. 原文完全未出现 → 判定为模型臆造，`assigneeId = null`，界面显示“待指派”；
6. 模型未返回姓名时，才启用有限上下文窗口兜底。

### 4.2 前端：会议详情审核与待办中心

- 会议详情（`MeetingTodosSection.tsx`）：展示草稿待办审核区与已派发待办列表，支持单条确认、修改负责人/截止时间与批量确认。
- 待办中心（`TodosPage.tsx`）：支持 `mine`（待我处理）/ `draft`（待确认）/ `created`（我发起的）/ `overdue`（已逾期）/ `all`（全部）视图切换，以及列表（`list`）/ 看板（`board`）双视图与排序筛选。

### 4.3 后端：事务内落库、发信与审计

`TodoService.dispatchInternal()` 在同一个 `@Transactional` 中完成：

```text
1. assignee_id = 选中员工
2. due_time = 选中截止时间
3. status = PENDING
4. dispatch_status = DISPATCHED
5. dispatched_at = now
6. dispatcher_id = 当前操作人
7. 给负责人发 TODO_ASSIGNED 站内信
8. 写 operation_log（TODO / DISPATCH）
```

注意：`dispatch` 不覆盖 `creator_id`，确保审计上清楚区分“谁建的、谁派的”。

## 5. 主要接口

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/todo/summary?userId=` | 汇总待办各状态计数 |
| `GET` | `/api/todo/page?...&dispatchStatus=DRAFT&creatorId=` | 多条件分页查询 |
| `POST` | `/api/todo/{id}/dispatch?operatorId=` | 单条确认派发（仅 `DRAFT`） |
| `POST` | `/api/todo/dispatch-batch?operatorId=` | 批量确认派发 |
| `POST` | `/api/todo/{id}/reassign?operatorId=` | 已派发任务改派（重置为 `PENDING`） |
| `POST` | `/api/todo/{id}/status?status=&operatorId=` | 接单 / 开始 / 完成 / 取消 |
| `POST` | `/api/todo?creatorId=` | 创建待办（支持 `dispatchNow=true` 立即派发） |
| `POST` | `/api/todo/scan-overdue` | 手动触发一次逾期扫描 |

## 6. 已知边界

- 改派/取消目前按“管理员 / 创建人 / 派发人”校验，未引入按部门层级的数据范围隔离。
- 批量确认默认按当前 AI 建议值批量派发，需要逐条修改时可使用单条派发/编辑入口。
- 定时逾期扫描为周期任务（支持手动调用 `/api/todo/scan-overdue`）。
- 站内信幂等约束见 `db/migration_notify_unique.sql`，重复派发会被 `dispatch_status` 校验拦截。
