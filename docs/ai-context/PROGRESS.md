# 开发进度（PROGRESS）

> 快照时间：2026-11-14 下午（Asia/Shanghai）
> 状态口径：**已实现且验证通过 / 已实现未复验 / 正在开发 / 仅有计划** 四类严格区分。
> 本文件是项目记忆，不是承诺；任何“通过”都必须有命令、接口响应、数据库行或页面点测作为依据。

## 1. 当前总体状态

| 维度 | 状态 | 说明 |
|---|---|---|
| 业务主链 | 已实现，手工验证过 | 建会 → 开始/结束 → 纪要 → 待办 → 派发 → 接单/完成 → 通知 |
| 手动纪要 | 已实现，手工验证过 | 摘要/议题/决策/待办四块；草稿/发布；版本 |
| AI 纪要 | 已实现，有成功任务与数据库产物 | 本地 whisper + Ollama；只产草稿，人工发布/派发 |
| 摘要 AI 识别 | 已实现，手工验证过 | 手写摘要 → AI 填议题/决策/待办；不落库 |
| 待办派发 | 已实现，手工验证过 | 草稿/已派发分离、批量、改派、接单/开始/完成 |
| 自动化测试 | **已实现** | 9 个测试类、84 个用例；`mvn test` 全通过（2026-11-14） |
| Git 版本管理 | **已建立** | 2026-11-14 初始化 `main`；当前功能分支 `feat/multi-file-batch-minutes`；提交规范见 `docs/GIT_WORKFLOW.md` |
| 当前服务 | **运行中（2026-11-14 21:56 重启）** | `localhost:8080` 监听最新 jar；`/api/health` 返回 `db=13` |
| 文档 | 本次建立 | `docs/ai-context/` 六份文档 |

结论：**课程演示主链基本完成，演示环境已于 2026-11-14 17:12 恢复；工程化、测试、权限加固尚未完成。** 不能表述为“项目全部做完”或“生产可交付”。

## 2. 已完成且验证通过

### 2.1 基础设施与业务底座

| 项 | 证据/路径 | 状态 |
|---|---|---|
| Spring Boot 启动类、异步、定时、Mapper 扫描 | `MeetingAiApplication.java` | 已实现；构建成功 |
| `Result/PageResult/BizException/GlobalExceptionHandler` | `common/` | 已实现；前端按 `code` 判断 |
| MyBatis-Plus 分页插件 | `MybatisPlusConfig.java` | 已实现 |
| 数据库 13 张表 | `db/schema.sql`、当前 `meeting_ai` | 已建；实际 13 张（含 `ai_batch_item`） |
| 部门树 / 员工 CRUD | `org/` | 已实现；页面可操作 |
| BCrypt 登录 | `auth/AuthService.java` | 已实现；无 Session/Token |
| 会议 CRUD、参会人、上传 | `meeting/` | 已实现；手工验证 |
| 纪要版本、手动纪要、发布 | `minutes/` | 已实现；手工验证 |
| 待办创建/派发/改派/状态/逾期 | `todo/` | 已实现；手工验证 |
| 站内信 | `notify/` | 已实现；页面可查看 |
| 审计日志 | `common/AuditService.java` | 已实现；`operation_log` 有记录 |
| 健康检查 | `HealthController.java` | 已实现；服务运行时可用 |

### 2.2 会议时间与地点改造（最近一轮）

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 结束时间不手填 | 新建表单只显示提示，不渲染结束时间输入 | `app.js openMeetingModal` |
| 结束时间自动记录 | `ONGOING → FINISHED` 写 `endTime=LocalDateTime.now()` | `MeetingService.changeStatus`；数据库会议 11 `end_time=2026-11-14 08:38:33` |
| 开始时间本地时区 | `localDateTimeValue()` 用浏览器本地时间；不再 `toISOString().slice(0,16)` | `app.js`；新建默认时间已显示 `08:32`（历史点测） |
| 开始时间不能晚于实际结束 | 编辑时校验 `startTime < endTime` | `MeetingService.update`；历史 API 实测返回 400 |
| 地点可编辑/可清空 | 空字符串 `trimToNull` 后存 `NULL` | `MeetingService.create/update`；历史 API 实测可清空 |
| 非组织者不能改会议 | `ADMIN` 或组织者；否则 403 | `MeetingService.checkManagePermission`；历史 API 实测 `userId=2` 返回 403 |
| 已发布会议不能改 | `PUBLISHED` 直接 403 | `MeetingService.update` |
| 编辑入口不重复弹窗 | 复用 `openMeetingModal(meeting)`；详情按钮仅 `canEditMeeting(m)` 显示 | `app.js` |
| 列表/详情时间展示 | `部门 · 开始–结束`；无结束显示“开始”；详情显示“结束后自动记录/未记录”+时长 | `meetingTimeRange/meetingEndText/meetingDurationText` |
| 静态缓存版本 | `app.css?v=20261114a`、`app.js?v=20261114a` | `app.html` |

### 2.3 手动纪要与待办

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 摘要 | 文本域 + `0/2000` 计数；后端必填、≤2000 | `app.js`、`MinutesService.validateAndNormalize` |
| 议题/结论 | 编号卡片行，可增删；后端清洗 JSON | `topicEditorRow`、`normalizeArray` |
| 决策/依据 | 编号卡片行；依据可选 | `decisionEditorRow` |
| 手动待办 | 内容/负责人/截止/优先级；负责人限会议成员 | `todoEditorRow`、`parseManualTodos` |
| 待办落库 | `source=MANUAL`、`need_review=0`、`dispatch_status=DRAFT` | `syncManualTodos` → `TodoService.create` |
| 保存/发布 | 底部「仅保存草稿 / 取消 / 保存并发布」 | `saveMinutes` |
| 版本 | 已发布后「新建纪要版本」，预填当前内容 | `openMinutesModal('new')`、`nextVersion` |
| 已发布只读 | `PUT` 拒绝；页面显示只读提示 | `MinutesService.update`、`renderMinutes` |

### 2.4 摘要 AI 识别

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 入口 | 摘要旁「AI 识别议题/决策/待办」 | `app.js #aiExtract` |
| 接口 | `POST /api/minutes/ai/extract?userId=`，body `{meetingId,summary}` | `MinutesController.extract` |
| 输出 | `topics/decisions/todos`，不落库 | `MinutesSummaryAiService.extract` |
| 负责人 | 解析成会议成员 ID（组织者+参会人） | `MinutesSummaryAiService.memberIds` |
| 截止时间 | 模型只抄原文，Java `DateResolver` 换算 | `summaryExtractSystem`、`DateResolver` |
| 替换确认 | 已有内容时 `window.confirm`，用户确认后才替换 | `app.js` |
| 权限 | 与编辑当前纪要一致：ADMIN/组织者/纪要创建人 | `MinutesService.assertCanExtract` |

### 2.5 AI 流水线与待办

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 异步任务 | `@Async("aiExecutor")`，状态逐步落库 | `AiTaskRunner` |
| 转写 | whisper / mock 两个 provider | `WhisperTranscribeService`、`MockTranscribeService` |
| 切块 | 1200 字、100 重叠，优先句号/问号/分号 | `TextChunker` |
| 逐块抽取 | Ollama `format=json`；写调用日志和产物 | `MinutesPipeline.extract`、`AiTraceService` |
| 归并 | LLM 归并；失败退化为本地合并 | `MinutesPipeline.merge` |
| 归一化 | 人名白名单、日期换算、去重、置信度 | `MinutesPipeline.normalize`、`AssigneeResolver`、`DateResolver` |
| 落库 | AI 纪要草稿 + 4 类 AI 待办草稿 | `MinutesService.saveAiDraft`、`TodoService.createAiTodos` |
| 人工闸门 | AI 待办 `DRAFT`，确认派发才通知 | `TodoService.dispatch` |
| 失败重试 | `FAILED` 才能 retry | `AiTaskService.retry` |

当前数据库 `ai_task` 有 4 条成功任务（`status=SUCCESS`，progress 100）：

| id | 会议 | 耗时 | 创建时间 |
|---|---|---|---|
| 1 | 会议 1 | 30,613 ms | 2026-11-13 13:39:28 |
| 2 | 会议 4 | 36,247 ms | 2026-11-14 08:12:49 |
| 3 | 会议 5 | 105,514 ms | 2026-11-14 08:23:00 |
| 4 | 会议 12 | 35,356 ms | 2026-11-14 08:47:16 |

### 2.6 待办派发与执行

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 草稿/已派发分离 | `dispatch_status=DRAFT/DISPATCHED` | `db/migration_dispatch.sql`、`TodoService` |
| 单条确认 | `POST /{id}/dispatch`，只允许 DRAFT | `TodoService.dispatch` |
| 批量确认 | `POST /dispatch-batch`，逐条校验 | `TodoService.batchDispatch` |
| 改派 | `POST /{id}/reassign`，重置 PENDING，新旧负责人都通知 | `TodoService.reassign` |
| 接单/开始/完成 | 只有负责人本人；ADMIN/创建人不能代替 | `TodoService.changeStatus` |
| 取消 | 负责人/ADMIN/创建人/派发人 | `checkManagePermission`、`changeStatus` |
| 逾期 | 每天 09:00 + 手动扫描；只扫已派发 | `TodoScheduler`、`scanOverdue` |
| 前端页签 | 待确认 / 待我接收 / 我负责 / 全部 | `renderTodos` |
| 前端动作收敛 | 一行最多一个主按钮 + 更多 | `todoActions` |

### 2.7 文件预览与后台任务中心（最近一轮）

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 录音在线播放 | `GET /api/file/{id}/preview` 直接流式输出；支持 `Range`，返回 206；`<audio>` 可拖动进度条 | `FileController.preview`；实测 `Content-Range: bytes 0-1023/2828010` |
| 文字稿预览 | `GET /api/file/{id}/text`：TEXT 读文件，AUDIO 返回会议转写全文 | `FileService.text`；会议 3 实测返回全文 |
| 预览弹窗 | 文件名/「预览」按钮打开 `.preview-modal`；录音含播放器 + 文字稿，文字稿只展示文本；支持 ×、底部关闭、点击遮罩、Esc | `app.js previewFile/cleanupModalRoot`；浏览器实测通过 |
| 任务持久化 | 解析任务仍在服务端 `@Async("aiExecutor")` 执行，不随页面销毁；前端 `state.tasks(Map)` + 单轮询器跟踪多个任务 | `AiTaskRunner.run`、`app.js pollTrackedTasks` |
| 跨页面进度 | 右下角 `#taskDock` 常驻，切路由不清任务；完成/失败保留 2 分钟结果卡，点击回会议详情 | 浏览器实测：工作台→待办中心仍常驻；后台转 SUCCESS 后卡片自动更新并可跳 `#meeting/3` |
| 刷新恢复 | `GET /api/ai/task/running` 返回所有执行中任务（带会议标题） | `AiTaskController.running`；实测返回 `产品需求评审/EXTRACTING/70%` |
| 无内存泄漏 | 全局只有一个 `setInterval`；`beforeunload` 清理轮询、结果卡定时器与 Esc 监听；预览关闭时暂停并卸载音频 | `app.js stopTaskPoller/cleanupModalRoot` |

### 2.8 多文件批量生成统一纪要（本版新增）

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 批量预检 | `GET /api/file/batch-precheck` 返回文件数、总大小、音频时长、预计耗时、不可用原因和限制提示 | 会议 3 实测 `eligible=2`、音频 71 秒、预计 1–2 分钟；会议 6 实测文本批量预计 1 分钟 |
| 批量任务 | `POST /api/file/batch-parse` 创建批次 + `ai_batch_item` 明细；同会议只能有一个运行中任务 | 实测 2 个 txt 批次日志 `succeeded=2`、`currentFile=null` |
| 逐文件处理 | 音频 ASR / txt 读取 → 纠错 → 切块 → 抽取 → 文件级归并；逐文件写 `parse_status` 与 `extract_json` | `AiTaskRunner.runBatch/processBatchItem`；文件卡片实时变为转写中/抽取中/已解析 |
| 跨文件归并 | `MinutesPipeline.mergeFiles` 把各文件结果合成一份草稿；失败退化为本地合并 | 2 个 txt 实测生成 1 份纪要，摘要覆盖两份文件 |
| 来源标签 | `meeting_minutes.source_files` 保存成功/失败文件；topics/decisions 的 `sourceFiles`、todos 的 `sourceFile` 逐条保留 | UI 实测来源区显示 `batch-a.txt`、`batch-b.txt` |
| 冲突待确认 | 跨文件矛盾不自动裁决，写入 `meeting_minutes.conflicts` 并在纪要卡片展示双方说法和来源 | 构造 JWT/Session 矛盾实测：冲突区 1 条，双方来源正确 |
| 缺失文件提示 | 部分失败仍生成草稿，任务 `PARTIAL_SUCCESS`，来源区红色标出未纳入文件 | `ai_task.batch_failed` + `source_files.status=FAILED` |
| 语义去重 | `MinutesPipeline` 对决策做前缀+尾部二元词去重，合并 sourceFiles | 单测 `MinutesPipelineTest`；实测 JWT 重复决策合并为 1 条且来源为两个文件 |
| 任务中心 | Dock 显示批量总数/成功/失败/当前文件；文件卡片逐文件更新，不强制刷新 | 浏览器实测：全选 → 预检 → 开始生成 → Dock 进度 → 完成后统一草稿 |

## 3. 已实现但尚未复验

以下功能有代码和历史手工验证，但**最近一次构建之后没有完整回归**；不要把它们写成“最新构建已验证通过”：

- 会议编辑的 403、开始时间晚于结束 400、地点清空：历史 API 点测通过，最近构建后未重跑。
- 手动纪要的“保存草稿 / 保存并发布 / 新版本”完整链路：历史 UI 点测通过，最近构建后未重跑。
- 摘要 AI 识别的替换确认、空结果提示：历史 UI 点测通过。
- AI 流水线的失败重试、Ollama 不可用降级：历史设计验证；服务已恢复，但最近未复跑降级场景。
- 待办批量确认、改派通知、逾期扫描：历史 UI/API 点测；当前数据库有相应状态，但未重新执行。

## 4. 正在开发 / 本次任务

| 项 | 状态 | 说明 |
|---|---|---|
| `docs/ai-context` 六份文档 | 正在收尾 | 本文件即其中一份；其余五份同步编写 |
| 文档与代码交叉校验 | 待完成 | 见任务 #5 |
| 演示环境恢复 | 未执行 | 检查时 8080 未监听；没有擅自重启或改数据 |

> 本次任务**不修改任何业务代码**，只新增/维护文档。

## 5. 尚未开发（计划/想法，不是已完成）

| 项 | 优先级 | 说明 |
|---|---|---|
| 自动化测试 | P1 | 状态机、权限、纪要版本、待办派发、日期解析、AI 归一化都缺测试 |
| Git 版本管理 | P1 | 当前无法追溯/回滚；建议初始化并建立提交规范（需用户同意） |
| 生产级认证/授权 | P1 | Session/Token、接口鉴权、角色校验、部门数据范围 |
| 会议/待办接口权限补齐 | P1 | 删除、状态变更、待办更新/删除、AI 任务创建 |
| SSE/WebSocket 进度 | P3 | 当前 2 秒轮询；不是演示阻塞项 |
| 说话人分离 | P3 | 多人会议无法区分谁在说 |
| 结果缓存 | P3 | `ai_task.transcript_hash` 已预留，未启用 |
| RAG/向量库 | P3 | 当前切块+归并，不做检索增强 |
| 部门数据范围 | P2 | 待办/会议按本人/本部门/下级部门过滤 |
| 前端模块化 | P3 | 1719 行 `app.js` 单文件，后续可拆但不影响当前演示 |

## 6. 当前已知 Bug / 风险

> 按严重度排序；“证据”列是代码路径或当前数据，不是猜测。

| # | 严重度 | 问题 | 证据 | 影响 |
|---|---|---|---|---|
| B1 | 已解决 | 8080 服务曾未运行 | 2026-11-14 17:10 启动最新 jar；17:12 `/api/health` 返回 `db=11` | 已恢复；终端/机器重启后需要重新启动 |
| B2 | 已解决 | Git 仓库曾未建立 | 2026-11-14 执行 `git init -b main`；`git status` 显示 `On branch main` | 已有版本记录；但历史只从当前基线开始，之前改动不可追溯 |
| B3 | 高 | 没有自动化测试 | `backend/src/test` 为空；构建 `-DskipTests` | 所有质量结论只能靠手工点测，回归成本高 |
| B4 | 高 | 权限多处缺失 | `MeetingController.delete/changeStatus` 无 userId；`TodoController.update/delete` 无权限；`User/Dept/AiTask` 无角色校验 | 任意调用者可改数据；课程演示可接受，但不能称生产安全 |
| B5 | 高 | 上传转写会绕过 `FINISHED` 直接进 `MINUTES_PENDING` | `MeetingService.applyTranscript` 对非 PUBLISHED/CANCELLED 一律置 `MINUTES_PENDING` | 会议未经“结束会议”就进入纪要待确认，且 `end_time` 仍为 NULL；当前会议 12 即 `MINUTES_PENDING + end_time=NULL` |
| B6 | 中 | AI 纪要草稿创建人硬编码为 `1L` | `MinutesService.saveAiDraft` → `newMeetingMinutes(meetingId, 1L)` | 非管理员组织者的 AI 草稿，`created_by` 仍是 1；权限/审计语义不准确 |
| B7 | 中 | AI 识别出的待办可能没有负责人，但保存要求每行必须有负责人 | `summaryExtractSystem` 允许 `assignee=""`；`collectTodoRows` 对非空行强制要求 assigneeId | AI 识别后用户必须逐条指派，否则无法保存；与“AI 加速、功能不缺失”的体验目标有落差 |
| B8 | 中 | AI 摘要截 300 字，手动摘要上限 2000 字 | `MinutesPipeline.normalize`；`MinutesService` / `MinutesSummaryAiService` | 同一场会议两种来源的摘要长度不一致；AI 长会议摘要信息会被截断 |
| B9 | 中 | `MeetingForm.endTime` 是历史兼容字段 | DTO 仍有 `endTime`；`create` 强制 null、`update` 忽略 | 外部调用方传 endTime 不会生效；文档/接口易误解 |
| B10 | 中 | 会议 10 的开始时间是 `2026-11-14 00:37:00` | 当前 `meeting` 表 | 呈 UTC 形态，和本地 08:37 不一致；代码已改本地时间，但这条历史数据来源不明，不能自动改 |
| B11 | 中 | 会议 4/5 已发布但 `end_time=NULL` | 当前 `meeting` 表 | 详情显示“未记录”；旧逻辑没有记录结束时间，不能凭推测补 |
| B12 | 中 | 前端静态版本只覆盖 `app.html` | `app.html` 的 `?v=20261114a`；`index.html` 的 `app.css` 无版本 | 修改 `app.js/app.css` 后若忘记 bump，浏览器可能继续用旧脚本；会议 10 的 00:37 可能与此有关 |
| B13 | 中 | `TodoService.summary.total` 是全局总数，普通用户“全部”页签也取全局分页 | `TodoService.summary`、`renderTodos` 的 `all` 分支 | 普通员工可能看到全公司待办；不是数据隔离 |
| B14 | 低 | `TodoService.page` 默认无用户范围过滤 | `TodoController.page` 参数均可空 | 直接调用接口能看到全局数据 |
| B15 | 低 | 站内信幂等键是 `user+type+bizId` | `NotifyService.send` | 同一业务对象向同一用户重复派发不会再次通知；这是设计选择，但改派/重复操作时需注意 |
| B16 | 低 | MyBatis-Plus 配了 `logic-delete-field: deleted`，表里没有 `deleted` 字段 | `application.yml`、`db/schema.sql` | 逻辑删除未实际启用；不要误以为删除是软删除 |
| B17 | 低 | 会议 10–12 是工作/测试数据，标题为「3」「4」「5」 | 当前 `meeting` 表 | 当前库不是 README 里“两场答辩数据”的干净状态；演示前要先决定是否清理，不能擅自删 |
| B18 | 低 | 旧文档存在与代码不一致的表述 | `docs/待办派发工作流.md` 写 `CANCELLED` 允许 `MANAGER`，代码只认 ADMIN/创建人/派发人/负责人 | 以代码为准；后续 Agent 不要照旧文档实现 |

## 7. 当前数据库快照（只读查询）

查询时间：2026-11-14 下午。以下数据会随演示操作变化，不是永久基线。

| 表 | 行数 |
|---|---|
| `sys_dept` | 8 |
| `sys_user` | 7 |
| `meeting` | 7 |
| `meeting_participant` | 26 |
| `meeting_minutes` | 7 |
| `todo_item` | 20 |
| `notify_message` | 39 |
| `ai_task` | 4 |
| `ai_artifact` | 18 |
| `ai_call_log` | 4 |
| `operation_log` | 34 |

### 7.1 会议

| id | 标题 | 状态 | 开始 | 结束 | 地点 |
|---|---|---|---|---|---|
| 1 | 登录模块评审会 | PUBLISHED | 2026-11-13 10:00:00 | 2026-11-13 10:40:00 | 3F 会议室 |
| 2 | 前端周会 | PUBLISHED | 2026-11-13 14:00:00 | 2026-11-13 15:00:00 | 2F 小会议室 |
| 4 | 1 | PUBLISHED | 2026-11-14 08:12:00 | NULL | 空 |
| 5 | 2 | PUBLISHED | 2026-11-14 08:22:00 | NULL | 空 |
| 10 | 3 | DRAFT | 2026-11-14 00:37:00 | NULL | NULL |
| 11 | 4 | FINISHED | 2026-11-14 08:38:00 | 2026-11-14 08:38:33 | 会议室 |
| 12 | 5 | MINUTES_PENDING | 2026-11-14 08:46:00 | NULL | 会议室 |

### 7.2 纪要

| id | 会议 | 版本 | 来源 | 状态 | 发布时间 |
|---|---|---|---|---|---|
| 1 | 1 | v1 | AI | PUBLISHED | 2026-11-13 15:54:00 |
| 3 | 1 | v2 | MANUAL | PUBLISHED | 2026-11-13 15:54:23 |
| 6 | 1 | v3 | MANUAL | PUBLISHED | 2026-11-13 16:16:05 |
| 2 | 2 | v1 | MANUAL | PUBLISHED | 2026-11-13 13:40:10 |
| 7 | 4 | v1 | AI | PUBLISHED | 2026-11-14 08:24:31 |
| 8 | 5 | v1 | AI | PUBLISHED | 2026-11-14 08:37:10 |
| 9 | 12 | v1 | AI | DRAFT | — |

### 7.3 待办

当前 20 条：AI 与 MANUAL 混合，状态包含 `DOING/PENDING/OVERDUE`，派发状态包含 `DRAFT/DISPATCHED`。其中：

- 会议 12 的 4 条 AI 待办均为 `DRAFT`，`need_review=1`，等待确认；
- 会议 1 有 4 条 AI 已派发（含 1 条 `DOING`、3 条 `PENDING`）和 3 条手动已派发；
- 会议 5 的 4 条 AI 待办已派发为 `PENDING`；
- 会议 2 有 1 条手动待办 `PENDING`。

### 7.4 运行状态

| 项 | 值 |
|---|---|
| 最新 jar | `backend/target/meeting-ai-0.0.1-SNAPSHOT.jar` |
| jar 构建时间 | 约 `2026-11-14 21:56` |
| 8080 | **已监听（2026-11-14 21:56）**；`/api/health` 返回 `code=0`、`db=13` |
| Java 进程 | 已启动最新 jar；进程处于运行状态 |
| 数据库 | 可连接，`meeting_ai` 13 张表 |
| 页面最小回归 | 2026-11-14 17:12–17:15 完成：会议/待办/组织/消息四页、会议详情、新建会议弹窗均正常；控制台无报错 |

## 8. 最近完成的工作（按时间倒序）

**2026-11-14 22:10 多文件批量生成统一纪要**：新增 `ai_batch_item` 表与 `meeting_file.content/content_source`、`ai_task.batch_*`、`meeting_minutes.source_files/conflicts/batch_task_no`；启动时通过 `BatchSchemaInitializer` 幂等补字段。新增批量预检与批量解析接口；`AiTaskRunner` 逐文件转写/读取、抽取、文件级归并，再跨文件归并成一份草稿；支持 `PARTIAL_SUCCESS`、缺失文件提示、来源标签与冲突待确认。前端文件卡片支持全选/批量生成、预检弹窗、Dock 批量进度和逐文件状态；纪要编辑器保存后保留来源标签。新增 `MinutesPipelineTest` 与批量接口单测，`mvn test` 84/84；真实双 txt 批量任务 2/2 成功（约 30 秒），浏览器实测全流程通过；临时会议与测试草稿已清理，演示数据恢复为 5 会议/2 纪要/7 待办/2 AI 任务。

**2026-11-14 21:20 文件预览与后台任务持久化**：新增 `GET /api/file/{id}/preview`（流式 + Range 206）和 `GET /api/file/{id}/text`；会议文件列表支持点文件名/「预览」打开非全屏弹窗，录音含 `<audio controls>` 与对应文字稿，文字稿只读展示，支持 ×/底部按钮/遮罩/Esc 关闭并在关闭时销毁音频。前端轮询从单例 `pollTimer` 改为全局 `state.tasks` Map + 单一轮询器 + 右下角任务 Dock，切换路由不再清除任务；新增 `GET /api/ai/task/running`，页面刷新可恢复执行中任务；任务完成不强制跳转，结果卡保留 2 分钟可点击回到会议。新增 6 个单元测试（FileService 预览/文本 5 个、AiTaskService running 1 个），`mvn test` 75/75 通过；T-51/T-52 浏览器实测通过；临时测试任务已清理。

**2026-11-14 20:50 演示数据重置**：执行 `db/demo_dataset.sql`，10 张业务/日志表清空后行数全部为 0；写入 5 场会议（覆盖 5 种状态）、18 条参会人、2 个文件、2 份纪要、7 条待办、7 条通知、2 个 AI 任务与审计；接口与页面验证通过。执行前备份：`~/meeting_ai_backup_20261114_204915.sql`。

**2026-11-14 20:36 边界与并发测试**：新增 21 个边界用例（空值、2MB/2000 字/5 标签临界值、99 天与长文本极值、非法扩展名/分类/状态），全量 `mvn test` 69/69；10 并发派发测试发现重复派发缺陷，改为条件更新后 `{code=0:1, code=409:9}`；执行日志与报告留存于 `docs/自动化测试执行报告-20261114.md`。

**2026-11-14 20:27 长文本切块测试**：新增 `TextChunkerTest` 4 个用例（空文本、短文本单块、长文本按句切分且不超上限、无标点长文本完整覆盖）；全量 `mvn test` 48/48 通过。

**2026-11-14 20:26 录音全链路验证**：临时会议 22 上传 2.7MB mp3，ASR + 结构化抽取 26.6 秒 `SUCCESS`；文件 `AUDIO/SUCCESS`，纪要 `AI/DRAFT`（摘要 200+ 字、议题 2、决策 2），待办 4 条草稿；会议未结束保持 `DRAFT`，未被状态机旁路。录音场景因会议无参会人，人名不在白名单，待办按规则置为待指派。

**2026-11-14 20:24 全链路验证与组织编辑**：真实跑通“上传 txt → AI 解析 → 结构化纪要/决策/待办 → 自动分配 → 派发 → 站内信”链路（会议 21，12.7 秒 SUCCESS）；修复事务内创建任务导致异步线程读不到记录、任务永久 QUEUED 的问题（改为 `afterCommit` 触发）；补齐组织架构前端编辑：员工编辑（部门/角色/状态/重置密码）、部门编辑（名称/上级/负责人/排序）与删除确认，修复 MyBatis-Plus 忽略 null 导致负责人清不掉的问题。`mvn test` 44/44，T-45~T-47 通过。

**2026-11-14 20:15 文件管理与解析链路增强**：新增 `meeting_file` 表（启动幂等自检）；文件接口支持批量上传、分类/标签/文件名检索、标签编辑、单删/批删、指定文件解析；前端会议详情新增文件卡片、批量勾选、XHR 真实上传进度、失败重试、解析状态与错误展示；解析完成/失败回写文件状态，新增每 5 分钟超时回收；会议结束推送 `MEETING_FINISHED`；部门/员工维护仅 ADMIN，部门增加负责人有效性、层级环路校验；AI 摘要上限统一为 2000。`mvn test` 44/44，T-39~T-44 回归通过。

**2026-11-14 19:50 操作逻辑全链路优化**：新增工作台（待我处理/我发起的待确认/会议下一步）；会议详情改为“状态横幅 + 唯一主按钮 + 更多操作”；创建会议后直达详情；上传录音在会议结束后自动触发 AI；新增 `GET /api/ai/task/latest` 支持刷新恢复进度；待办页签改为“待我处理/我发起的/全部（管理角色）”；危险操作二次确认、写操作禁用、错误引导；收紧状态机：上传/转写不推进状态、`MINUTES_PENDING` 仅从 `FINISHED` 进入、结束会议有草稿纪要时自动待确认、取消会议禁止发布。`mvn test` 41/41 通过，T-33~T-38 回归通过。

**2026-11-14 19:35 补纪要/派发测试**：新增 `MinutesServiceTest` 6 个用例（已发布只读、摘要 2000 字上限、空摘要禁发布、重复发布、非创建人 403、组织者发布成功）；`TodoServiceTest` 增加 3 个派发用例（重复派发 409、非创建人 403、创建人派发成功并通知）；全量 `mvn test` 36/36 通过，未改业务代码。

**2026-11-14 19:31 最小单元测试**：新增 `backend/src/test/java` 下 4 个测试类、27 个用例：`DateResolverTest`（相对/绝对日期、跨月跨年、空输入）、`AssigneeResolverTest`（白名单命中、复核、臆造、上下文兜底、后缀清洗）、`MeetingServiceTest`（状态流转、结束时间、权限、非法流转）、`TodoServiceTest`（接单/完成/取消、越权、非法流转、草稿限制）；`mvn test` 27/27 通过，未改业务代码。

**2026-11-14 19:25 权限校验补齐**：会议删除/状态变更补 `operatorId`（ADMIN/组织者）；待办 `PUT/DELETE` 补 `operatorId`（ADMIN/创建人/派发人）；`/api/todo/page` 新增 `viewerId`，普通员工只看本人相关（负责人/创建人/派发人）；前端会议状态按钮与待办列表同步传参，`app.html` 版本号更新；`mvn package` 成功，T-28/29/30 实测通过；未改表结构、未 push。

**2026-11-14 17:12 演示环境恢复**：启动最新 jar；`/api/health` 返回 `code=0`、`db=11`；完成会议/待办/组织/消息四页、会议详情、新建会议弹窗的页面最小回归，控制台无报错。

**2026-11-14 项目速览**：新增 `docs/项目速览.md`，基于 ai-context 与源码做独立上手总结；核对 81 个 Java 文件、39 个接口映射、11 张表、1719 行 `app.js`；`/api/health` 返回 `code=0`、`db=11`；未改业务代码。

1. **2026-11-14 文档任务（本次）**：创建 `docs/ai-context/` 六份文档；只读盘点源码、数据库、接口、测试目录；未改业务代码。
2. **2026-11-14 会议时间/地点**：`MeetingService.create/update/changeStatus`、`MeetingController.update`、`app.js` 统一会议弹窗/本地时间/结束时间提示/编辑入口/列表时间范围/静态版本；`README.md`、`答辩材料/03-答辩讲稿与问答.md` 同步说明。
3. **2026-11-14 手动纪要增强**：`MinutesSummaryAiService`、`PromptTemplates.summaryExtractSystem`、`MinutesController.extract`、`app.js` 摘要 AI 按钮；支持摘要 → 议题/决策/待办，不落库。
4. **2026-11-13 手动待办与派发**：`MinutesForm.todos`、`MinutesService.parseManualTodos/syncManualTodos`、`TodoService.deleteManualDrafts/createAiTodos`、`TodoVO.minutesId`、`MinutesExtractResult.todos`；前端待办编辑区、派发/改派/批量/更多操作。
5. **2026-11-13 AI 流水线与演示基线**：`ai/` 包、`PromptTemplates`、`DateResolver`、`AssigneeResolver`、`TranscriptCorrector`；`docs/基线报告.md`、`docs/AI评测报告.md` 记录小样本评测。

## 9. 下一步优先级

### P0：恢复演示环境（已完成 2026-11-14 17:12）

1. 确认没有旧进程占用 8080；
2. 用最新 jar 启动（`nohup java -jar target/meeting-ai-0.0.1-SNAPSHOT.jar`），确认 `/api/health` 返回 `db=11`；
3. 打开 `/app.html`，确认静态资源不是旧缓存；会议/待办/组织/消息四页和新建会议弹窗已点测；
4. 不要删除当前会议 4/5/10/11/12，除非用户明确要求清理演示数据。

### P1：补齐质量与版本底线（部分完成 2026-11-14 19:50）

1. 已完成：`DateResolver`、`AssigneeResolver`、`MeetingService`、`TodoService`、`MinutesService`、`AiTaskService` 共 6 个测试类、41 个用例；
2. 已覆盖：会议状态机与结束时间、上传不推进状态、待办接单/完成/取消/派发与越权、纪要发布只读与摘要上限、日期跨月跨年、人名对齐、AI 最新任务查询；
3. 未覆盖：Controller/Mapper/数据库层、AI 流水线；
4. 已完成：Git 初始化与提交规范。

### P2：权限与数据范围（部分完成 2026-11-14 19:25）

1. 已完成：会议删除/状态变更补 `operatorId` + ADMIN/组织者校验；
2. 已完成：待办 `PUT/DELETE` 补 `operatorId` + ADMIN/创建人/派发人校验；
3. 未完成：用户/部门/AI 任务的角色校验；
4. 部分完成：待办列表 `viewerId` 让普通员工只看本人相关；本部门/下级部门范围未做。

### P3：体验与一致性

1. 决定 AI 摘要 300 字与手动 2000 字是否统一；
2. 解决 AI 识别待办无负责人时的保存阻塞（允许先保存为空负责人，或强制在表单中指派）；
3. 决定是否清理会议 10–12，恢复 README 的两场干净演示数据；
4. 修复 `applyTranscript` 绕过 `FINISHED` 的状态语义（已完成 2026-11-14，见 D-023）；

## 10. 整体完成度判断

- **业务功能**：演示主链完整，手动与 AI 两条路径都有；可支撑答辩第一、二幕。
- **AI 能力**：小样本可演示，但只有 1 段 70 秒录音的评测，不能宣称真实会议准确率。
- **工程质量**：Git 已初始化，但无自动化测试、权限不完整，属于课程演示级。
- **当前可演示性**：**8080 已启动并完成最小页面回归**；数据库有工作数据，演示前要确认是否清理。服务是 `nohup` 启动的本地进程，终端/机器重启后需要重新启动。

后续任何 Agent 不得把“已实现”自动写成“已验证通过”；验证结果只写进 [TESTING.md](TESTING.md)，进度只写进本文件。
