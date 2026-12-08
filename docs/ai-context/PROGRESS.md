# 开发进度（PROGRESS）

> 快照时间：**2026-12-07（Asia/Shanghai）**
> 状态口径：**已实现且验证 / 已实现未复验 / 计划中 / 未实现** 四类严格区分。
> 本文件是项目记忆，不是承诺；任何“通过”都必须有命令、接口响应、数据库行或页面点测作为依据。
> 数字口径见 [FACTS.md](FACTS.md)；文档同步规则见 [DOC_SYNC.md](DOC_SYNC.md)。

## 1. 当前总体状态

| 维度 | 状态 | 说明 |
|---|---|---|
| 业务主链 | 已实现，已验证 | 建会 → 开始/结束 → 纪要 → 待办 → 派发 → 接单/完成 → 通知/审计 |
| 手动纪要 | 已实现，已验证 | 摘要/议题/决策/待办四块；草稿/发布；版本 |
| AI 纪要 | 已实现，已验证 | 本地 whisper + Ollama/云端；只产草稿，人工发布/派发 |
| AI 引擎设置（本地 ↔ 云端） | 已实现，已验证（桩服务） | ADMIN 前端保存即切换、无需重启；Key 只回显掩码；云端回归用本地 OpenAI 兼容桩，见 `docs/工作流优化计划.md` §9 |
| 摘要 AI 识别 | 已实现，已验证 | 手写摘要 → AI 填议题/决策/待办；不落库 |
| 待办派发 | 已实现，已验证 | 草稿/已派发分离、批量、改派、接单/开始/完成、便签拖拽 |
| 会议文件 | 已实现，已验证 | 多文件上传、标签、Range 预览、逐文件解析、批量生成 |
| 网页录音 | 已实现，已验证 | 浏览器录音 → 上传 → 结束会议后一键整理 |
| 全局检索 | 已实现，已验证 | 会议/纪要/待办/文件四类；无数据范围过滤 |
| 会议统计 | 已实现，接口验证 | 仅后端接口，无前端页面；课程 Web 组件演示 |
| 自动化测试 | **已实现** | 23 个测试类、178 个用例（165 单元 + 13 集成）；2026-12-08 `mvn test` 178/178 |
| Git 版本管理 | 已建立 | `main` 分支；HEAD `ff55840`（2026-12-07）；基线标签 `baseline-2026-12-05`（`0bf0226`）；工作区有答辩材料进行中改动 |
| 当前服务 | **未运行** | 2026-12-07 检查 8080 未监听；用 `./start.sh` 启动 |
| 文档 | **本次已同步** | FACTS + 六份上下文 + 数字镜像文档对齐云端 LLM 后的 125/15/120/18/68；根路径改为相对仓库根 |

结论：**课程范围（功能 + 测试 + 文档 + 演示）已完成，处于可继续开发期**（2026-12-07 解除"答辩前冻结"状态判定，见 D-036）；生产化增强（鉴权、数据范围、CI）未开始。不能表述为"生产可交付"。

## 2. 已完成且验证

### 2.1 基础设施与业务底座

| 项 | 证据/路径 | 状态 |
|---|---|---|
| Spring Boot 启动类、异步、定时、Servlet 组件扫描 | `MeetingAiApplication.java` | 已实现；构建成功 |
| `Result/PageResult/BizException/GlobalExceptionHandler` | `common/` | 已实现；前端按 `code` 判断 |
| MyBatis-Plus 分页插件 | `MybatisPlusConfig.java` | 已实现 |
| 数据库 13 张表 | `db/schema.sql`、当前 `meeting_ai` | 已建 |
| 部门树 / 员工 CRUD | `org/` | 已实现；写操作仅 ADMIN |
| BCrypt 登录 + Session/Cookie | `auth/` | 已实现；前端仍以 localStorage 为主 |
| 会议 CRUD、参会人、模板、上传 | `meeting/` | 已实现；手工 + 集成验证 |
| 会议文件、预览、批量解析 | `file/` | 已实现；接口 + UI 验证 |
| 纪要版本、手动纪要、发布 | `minutes/` | 已实现；手工 + 集成验证 |
| 待办创建/派发/改派/状态/逾期 | `todo/` | 已实现；手工 + 集成验证 |
| 站内信、审计 | `notify/`、`common/AuditService` | 已实现 |
| 全局检索、统计 | `search/`、`statistics/` | 已实现；检索 UI 验证，统计仅接口 |
| 健康检查 | `HealthController.java` | 已实现；服务运行时可用 |

### 2.2 会议时间、模板与文件

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 结束时间不手填 | 新建表单只显示提示 | `app.js openMeetingModal` |
| 结束时间自动记录 | `ONGOING → FINISHED` 写 `endTime=now()` | `MeetingService.changeStatus` |
| 开始时间本地时区 | `localDateTimeValue()` | `app.js` |
| 开始时间不能晚于实际结束 | 编辑时校验 | `MeetingService.update` |
| 地点可编辑/可清空 | `trimToNull` | `MeetingService.create/update` |
| 非组织者不能改会议 | ADMIN/组织者 | `MeetingService.checkManagePermission` |
| 已发布会议不能改 | `PUBLISHED` 拒绝 | `MeetingService.update` |
| 5 种会议模板 | `GENERAL/REVIEW/WEEKLY/ONE_ON_ONE/RETRO`，影响 AI Prompt | `meeting.template_type`、`PromptTemplates.templateInstruction` |
| 多文件与标签 | `meeting_file`；≤5 标签；txt ≤2MB | `FileService` |
| 录音/文字稿预览 | `GET /api/file/{id}/preview` 支持 Range；`/text` 返回内容 | `FileController`、`app.js previewFile` |
| 批量生成 | 预检 ≤10 文件/≤1GB/≤3h；`ai_batch_item` 逐文件明细 | `FileService.batchPrecheck/batchParse`、`AiTaskRunner.runBatch` |
| 网页录音 | MediaRecorder → 上传 → 文件卡片 | `app.js startRecording/stopRecording`、`#recBar` |
| 转写分句联动 | `meeting_file.transcript_segments` | 录音预览与文字稿联动 |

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
| 替换确认 | 已有内容时 `window.confirm` | `app.js` |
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
| 落库 | AI 纪要草稿 + AI 待办草稿 | `MinutesService.saveAiDraft`、`TodoService.createAiTodos` |
| 人工闸门 | AI 待办 `DRAFT`，确认派发才通知 | `TodoService.dispatch` |
| 失败重试 | `FAILED` 才能 retry | `AiTaskService.retry` |
| 超时回收 | 每 5 分钟回收 30 分钟无进展任务 | `AiTaskScheduler` |
| 批量归并 | 逐文件抽取 + 跨文件归并；`PARTIAL_SUCCESS` | `AiTaskRunner.runBatch`、`MinutesPipeline.mergeFiles` |

### 2.6 待办派发与执行

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 草稿/已派发分离 | `dispatch_status=DRAFT/DISPATCHED` | `db/migration_dispatch.sql`、`TodoService` |
| 单条确认 | `POST /{id}/dispatch`，只允许 DRAFT | `TodoService.dispatch` |
| 批量确认 | `POST /dispatch-batch`，逐条校验 | `TodoService.batchDispatch` |
| 改派 | `POST /{id}/reassign`，重置 PENDING，新旧负责人都通知 | `TodoService.reassign` |
| 接单/开始/完成 | 只有负责人本人 | `TodoService.changeStatus` |
| 取消 | 负责人/ADMIN/创建人/派发人 | `checkManagePermission`、`changeStatus` |
| 逾期 | 每天 09:00 + 手动扫描；只扫已派发 | `TodoScheduler`、`scanOverdue` |
| 前端页签 | 待我处理 / 我发起的 / 全部 | `renderTodos` |
| 便签拖拽派发 | 草稿便签拖到同事卡片即派发 | `app.js` 便签墙 + `draggable` |
| 行内编辑/排序 | 截止/负责人/优先级/来源排序与行内改 | `todo-sort.js`、`openInlineEditor` |

### 2.7 JavaEE Web 组件与工程化

| 能力 | 实际实现 | 证据 |
|---|---|---|
| 原生 Servlet | `@WebServlet("/legacy/ping")` | `LegacyPingServlet` |
| Filter | `X-Trace-Id` + MDC | `RequestTraceFilter` |
| Interceptor | 写请求身份校验 | `LoginInterceptor`、`WebConfig` |
| Listener | 启动/停止摘要 | `StartupBanner` |
| redirect / forward | `/`、`/entry`、`/legacy/meeting/{id}` | `PageController` |
| 枚举 Converter | `String → MeetingStatus` | `MeetingStatusConverter` |
| 全局数据绑定 | 空串转 null、LocalDate 校验 | `GlobalBindingConfig` |
| AOP 监控 | Service 耗时/异常 | `ServiceTimingAspect` |
| 统一异常 | 含 `HandlerMethodValidationException → 400` | `GlobalExceptionHandler` |

### 2.8 测试与交付物

| 项 | 结果 | 证据 |
|---|---|---|
| 单元测试 | 107/107（13 类） | 2026-12-05 全量；`../JAVA会议纪要-归档/docs/testing/evidence/unit-test-summary.txt` 是旧的 12 类/105 快照 |
| 集成测试 | 13/13（真实容器 + 真实 MySQL） | `FullChainIntegrationTest` 9、`WebComponentsServerTest` 4；2026-12-07 Windows 复核机因本地 MySQL 授权失败未复跑，见 `TESTING.md` §4 |
| 全量测试 | 120/120（2026-12-05） | `README.md` §10、`docs/工作流优化计划.md` §9 |
| 接口黑盒 | 114/114 | `../JAVA会议纪要-归档/docs/testing/evidence/api-test-summary.json` |
| Web 组件 | 14/14 | `../JAVA会议纪要-归档/docs/testing/evidence/verify-fixes.log` |
| UI/兼容 | 21/22（Firefox 1 项环境阻塞） | `../JAVA会议纪要-归档/docs/testing/evidence/ui-test-summary.json` |
| 性能 | 5/5 达标 | `../JAVA会议纪要-归档/docs/testing/evidence/perf-summary.json` |
| 实验报告 | 70 页 docx/pdf | `../答辩材料/07-JavaEE期末大作业实验报告.*` |
| 使用说明书 | docx | `../答辩材料/06-软件使用说明书.docx` |
| 答辩演示 | 17 页 HTML + PDF | `../会议智记-答辩演示HTML源文件/` |

## 3. 已实现但未在最近构建后复验

以下功能有代码和历史验证，但**最近一次全量构建后没有逐项手工回归**；不要写成“最新构建已验证通过”：

- 会议编辑的 403、开始时间晚于结束 400、地点清空：历史 API 点测通过。
- 手动纪要的“保存草稿 / 保存并发布 / 新版本”完整链路：历史 UI 点测通过。
- 摘要 AI 识别的替换确认、空结果提示：历史 UI 点测通过。
- AI 流水线的失败重试、Ollama 不可用降级：历史设计验证；最近未复跑降级场景。
- AI 引擎切云端后的**真实供应商**连通：只用本地 OpenAI 兼容桩服务验证过协议与降级（关掉 `response_format`），未用真实厂商 Key 跑完整纪要链。
- 待办批量确认、改派通知、逾期扫描：历史 UI/API 点测；当前库有相应状态。
- Firefox 兼容：自动化环境无 Firefox，唯一阻塞项。

## 4. 未实现 / 计划中

| 项 | 优先级 | 说明 |
|---|---|---|
| 报告重建工具链迁入仓库 | P0 | `/tmp/report_work/` 易失；迁到 `tools/report/` 并改绝对路径 |
| 承接后环境回归 | P0 | `./start.sh status` → `mvn test` 120/120 → 演示库计数核对；本机需先配好 `meeting` 数据库账号 |
| 生产级认证/授权 | P1 | Spring Security + JWT/Session，替换演示级身份 |
| 部门数据范围隔离 | P1 | 经理“本人/本部门/下级部门”过滤 |
| 集成测试 CI 化 | P1 | 本地脚本或 GitHub Actions + 演示库零污染断言 |
| Firefox 真机验证 | P1 | 唯一兼容性阻塞项 |
| 说话人分离 | P2 | 多人会议无法区分谁在说 |
| AI 评测标注集 | P2 | 当前只报耗时/RTF，不报 CER/WER |
| 转写结果缓存 | P2 | `transcript_hash` 已预留，未启用 |
| ASR 纠错通用化 | P2 | 当前是内置词表，未做拼音对齐 |
| RAG / SSE | P3 | 课程范围明确不做；生产化再立项 |

## 5. 当前已知问题 / 风险

| # | 严重度 | 问题 | 证据 | 影响 |
|---|---|---|---|---|
| R1 | 中 | 权限仍是演示级 | `LoginInterceptor` 只校验身份存在；`/api/search`、`/api/statistics` 无范围过滤 | 不能公网暴露；答辩需说明边界 |
| R2 | 中 | AI 纪要草稿创建人硬编码 `1L` | `MinutesService.saveAiDraft` → `newMeetingMinutes(meetingId, 1L)` | 非管理员组织者的草稿所有者语义不准 |
| R3 | 中 | AI 识别待办可能无负责人，但保存要求每行有负责人 | `summaryExtractSystem` 允许空；`collectTodoRows` 强制 | 用户需逐条指派才能保存 |
| R4 | 中 | `TodoService.summary.total` 是全局总数 | `TodoService.summary`、`renderTodos` 的 `all` 分支 | 普通员工“全部”页签可能看到全局数据 |
| R5 | 中 | 全局搜索无权限过滤 | `SearchService.search` | 任意访问者（GET 不经过登录拦截）可搜全库 |
| R6 | 低 | `dispatch` 确认权限实际是创建人，不是组织者 | `checkConfirmPermission` | 注释与代码语义不一致 |
| R7 | 低 | 统计接口无前端页面、无测试 | `StatisticsController` | 仅课程组件演示 |
| R8 | 低 | `MeetingForm.endTime` 是历史兼容字段 | DTO 仍有；create 强制 null、update 忽略 | 外部调用易误解 |
| R9 | 低 | 集成测试依赖本地 MySQL | `FullChainIntegrationTest` | CI/换机需先准备数据库 |
| R10 | 低 | 前端单文件近 4000 行 | `app.js` | 大改易耦合 |
| R11 | 环境 | 8080 当前未监听 | 2026-12-05 检查 | 演示前需 `./start.sh` |

## 6. 当前数据库快照（标准演示态）

来源：`db/demo_dataset.sql`。2026-12-02 集成测试前后零污染。

| 表 | 行数 |
|---|---|
| `sys_dept` | 9 |
| `sys_user` | 6 |
| `meeting` | 5 |
| `meeting_participant` | 25 |
| `meeting_file` | 5 |
| `meeting_minutes` | 5 |
| `todo_item` | 48 |
| `notify_message` | 63 |
| `ai_task` | 3 |
| `ai_batch_item` | 0 |
| `ai_artifact` | 12 |
| `ai_call_log` | 3 |
| `operation_log` | 23 |

### 6.1 会议

| id | 标题 | 状态 | 开始 | 结束 | 地点 |
|---|---|---|---|---|---|
| 1 | 用户社群精细化运营专项推进会 | PUBLISHED | 2026-11-24 10:00 | 2026-11-24 11:00 | 3F 会议室 |
| 2 | 办公流程优化与物料统筹工作会议 | MINUTES_PENDING | 2026-11-30 14:00 | 2026-11-30 15:00 | 5F 小会议室 |
| 3 | 客户管理系统 2.0 迭代项目启动会 | PUBLISHED | 2026-11-27 15:00 | 2026-11-27 16:00 | 研发中心 3F 大会议室 |
| 4 | Q4 品牌推广专项落地会 | PUBLISHED | 2026-11-28 16:30 | 2026-11-28 17:30 | 市场中心 6F 会议室 |
| 5 | 年度客户答谢会筹备分工会 | PUBLISHED | 2026-11-16 10:00 | 2026-11-16 11:00 | 市场中心 6F 大会议室 |

### 6.2 纪要

| id | 会议 | 版本 | 来源 | 状态 |
|---|---|---|---|---|
| 1 | 1 | v1 | MANUAL | PUBLISHED |
| 2 | 2 | v1 | MANUAL | DRAFT |
| 3 | 3 | v1 | AI | PUBLISHED |
| 4 | 4 | v1 | AI | PUBLISHED |
| 5 | 5 | v1 | AI | PUBLISHED |

### 6.3 待办

48 条：DONE 11 / DOING 15 / PENDING 22；其中 28 条 AI、20 条 MANUAL。

- 会议 2 的 10 条手工待办均为 `DRAFT`，用于演示「确认派发」；
- 会议 3/4/5 的 AI 待办均已派发，状态混合 DONE/DOING/PENDING；
- 会议 1 的 10 条手工待办已派发。

### 6.4 运行状态

| 项 | 值 |
|---|---|
| 最新 jar | `backend/target/meeting-ai-0.0.1-SNAPSHOT.jar`（构建产物，不提交） |
| 8080 | **未监听（2026-12-05）**；启动后 `/api/health` 期望 `code=0`、`db=13` |
| 数据库 | 期望 `meeting_ai` 13 张表；以实际 `SHOW TABLES` 为准 |
| 演示文件 | `backend/uploads/demo_audio1~3.mp3`、`demo_note1~2.md` 已就位 |

## 7. 最近完成的工作（按时间倒序）

**2026-12-08 借鉴 meetdo 的四项能力（只借思路、代码自己写）**：目标是把开源项目 meetdo 的工程做法搬进现有 SSM 架构，不换语言（评分表 80 分挂在 Java SSM 上）。落地五件事：①ASR 纠错词表外置并由实测驱动——先比对 `ai_artifact` 的 `TRANSCRIBE_RAW` 与 `TRANSCRIBE` 量出真实命中率 2/6（33.3%），发现文档声称覆盖的 17 个错形里代码只覆盖 2 个，据此补齐到 23 条；②分块抽取失败改为记录缺口继续跑，新增 `meeting_minutes.gaps` 列与前端提示；③新增独立的质量复核阶段（`MinutesReviewer`），专查「原文依据能否在转写里定位」和「摘要是否只是复述标题」，纯规则不调模型；④新增会议类型证据门控（`MeetingTypeDetector`），规则先判、模型只能确认或降级；⑤纪要导出 Word/PDF（POI + PDFBox）。决策记为 D-037~D-041。测试由 120 增至 178，`check-doc-drift.sh` 11/11 PASS。**已知遗留**：门控只加在单文件路径（批量路径的转写逐文件产生，无法在抽取前统一判定）；PDF 导出依赖本机存在含中文字形的 TTF，换机器需配 `minutes.export.pdf-font`。

**2026-12-07 答辩材料出仓与冻结状态解除（本次）**：`答辩材料/`（25 个追踪文件）与 `会议智记-答辩演示HTML源文件/`（20 个）由用户移至仓库同级；仓内目录树条目删除，文字引用统一为 `../` 表示法。记录 D-036，并把"当前处于答辩前冻结期"的状态判定从 `PROJECT.md` §7、`PROGRESS.md` §1、`docs/README.md` §6、`项目进度说明.md` 与团队规范页眉五处解除；`团队协作规范.md` §4.3 三级冻结表保留为**预案**，未标注答辩日 D 前不生效。答辩件内的过期数字不再由本仓库负责同步。

**2026-12-07 历史测试资料出仓与迁移残留清理**：为防后续 Agent 读到过期口径，`docs/testing/` 整体（4 份 md + 29 evidence + 15 screenshots + 7 scripts）与 `docs/本轮优化测试报告.md`、`docs/自动化测试执行报告-20261114.md`、`docs/产品操作逻辑诊断与重构方案.md`、`.trae/documents/`、`.workbuddy-ai/` 移至仓库同级 `../JAVA会议纪要-归档/`（保留原相对结构，可整体回迁）；仓内新增指针 `docs/testing/README.md`，不含历史数字。`基线报告.md` 与 `AI评测报告.md` 留在仓内，因 D-0xx 与 `docs/README.md` §1 直接引用它们作证据。所有指向 `docs/testing/**` 的现行文档路径改为归档位置；删除 3 个 macOS `.DS_Store`；`start.sh` / `start.command` 恢复可执行位（换机时被降为 644）。决策记为 D-034（答辩前先建可讲述性，不做结构性重构）与 D-035（出仓），另见仓库根 `CONTEXT.md` 术语表。**已知遗留**：`../答辩材料/README.md` 两条 `../docs/testing/*.md` 链接现指向仓库外，按用户要求本轮不改答辩材料；测试脚本出仓后 `ROOT` 解析失效，重跑前需修正。

**2026-12-07 文档漂移修正**：`check-doc-drift.sh` 报 6 处 FAIL，根因是基线标签之后合入的云端 LLM 功能没有同步上下文。FACTS 基准改为 125 主源码 / 15 测试类 / 120 用例 / 18 MVC 类 / 68 方法级映射 / `?v=20261205p7`；六份上下文与 `docs/项目速览.md`、`docs/team/01-团队协作规范.md` 的数字镜像同步；`ARCHITECTURE.md` 补 4 个 `/api/ai/settings`、`/api/ai/status` 接口与 LLM 双后端；`DECISIONS.md` 新增 D-033；六份文档的根目录由 macOS 绝对路径改为**相对仓库根**；`app.js` 行数由 3975 更正为 4512。换机复核：Windows 机 `mvn -B test` 单元 107 全绿，13 个集成用例因本地 MySQL `meeting` 账号 `Access denied` 未跑通（环境未就绪，非回归）。

**2026-12-05/06 云端 LLM 备选与答辩材料**（`cc9d57e`、`459833b`、`a882037`、`771dc32`）：`LlmClient` 拆成接口，新增 `OllamaLlmClient` / `OpenAiCompatLlmClient` / `RuntimeLlmClient`；配置存本机 `~/.meeting-ai/llm-config.json`，ADMIN 前端保存后即时生效、无需重启；新增 `AiSettingsController`（settings 读/存/连通性测试）与 `AiStatusController`；前端状态栏与会议详情显示“本地/云端 + 模型名”；静态版本 `20261117e → 20261205p7`；测试增至 15 类/120 用例。云端回归用本地 OpenAI 兼容桩服务，见 `docs/工作流优化计划.md` §9。

**2026-12-05 目录整理**：根目录可见条目从 29 降到 16；132MB 项目归档移到 `~/Desktop/归档/`；`design-templates/` 与选题 PDF 归入 `docs/`；新增 `docs/README.md` 索引；清理 `.DS_Store`、`backend/nohup.out`、`.run/`、`.screenshots/`；答辩材料、答辩 HTML 与根目录 5 个演示源文件按课程/冻结要求保持原位。

**2026-12-05 基线固化与文档漂移修正**：提交 `0bf0226`（标签 `baseline-2026-12-05`，171 个文件）固化答辩前完整状态，工作区 clean；统一“待办确认派发=创建人/ADMIN”口径（README、AI 评测报告、架构文档）；修正手动纪要 `createdBy` 落库说明、AI 纪要 `1L` 已知限制、搜索“任意访问者（GET 无登录拦截）”口径与控制器计数口径；FACTS 补参会人 25 行，并注明 `information_schema.table_rows` 的 31 是 InnoDB 估算值、不能当事实。

**2026-12-03 文档同步**：新增 `FACTS.md`、`DOC_SYNC.md`、`check-doc-drift.sh`；按当前工作区代码重写六份上下文；修正测试口径（118）、表数（13）、摘要（2000）、Session/Cookie、search/statistics/web/aop 等漂移；检查脚本通过。

**2026-12-02 集成测试与缺陷修复**：新增 `FullChainIntegrationTest`（9）与 `WebComponentsServerTest`（4）；修复 Spring 6.1 `@Valid List<T>` 校验异常落 500 的问题（`GlobalExceptionHandler` 转 400）；`mvn test` 118/118；集成测试前后演示库零污染。

**2026-11-30 演示数据统一**：演示库改为根目录 5 个真实文件对应的 5 场会议；标准计数 9 部门/6 账号/5 会议/5 文件/5 纪要/48 待办/63 通知/3 AI 任务/23 审计；`db/demo_dataset.sql` 可重建。

**2026-11-16/17 UX 与录音**：会议纪要纸风格、便签拖拽派发、网页录音并自动上传整理、状态动作矩阵、hash 路由、待办口径、搜索深链、未保存提醒；新增 `todo-sort.js`。

**2026-11-14 文件与批量**：新增 `meeting_file`、预览（Range 206）、跨页面任务 Dock、多文件批量生成统一纪要（`ai_batch_item`、`PARTIAL_SUCCESS`、来源标签、冲突区）。

**2026-11-14 测试与权限**：补齐会议删除/状态、待办更新/删除权限；新增日期/人名/切块/会议/待办/纪要/AI/文件等单元测试；并发重复派发改为条件更新。

> 更早的历史见 Git 提交记录；不要把历史快照当作当前状态。

## 8. 下一步优先级

### P0：承接后先做

1. 环境回归：`./start.sh status`（未启动则 `./start.sh`）；`curl /api/health` 期望 `db=13`。
2. 全量测试：`cd backend && mvn -B test`，期望 120/120（换机先确认 `meeting` 账号可连 `meeting_ai`）。
3. 演示库核对：`db/demo_dataset.sql` 标准计数；确认 `backend/uploads/demo_*` 5 个文件存在。
4. 报告工具链迁移：`/tmp/report_work/` → 仓库 `tools/report/`，改绝对路径。

### P1：生产化增强

1. 生产级认证/授权（Spring Security + JWT/Session），保留现有 Service 角色校验。
2. 部门数据范围隔离（本人/本部门/下级部门）。
3. 集成测试 CI 化 + 演示库零污染断言。
4. Firefox 真机兼容验证。

### P2/P3：能力增强

1. 说话人分离、AI 评测标注集、转写缓存、ASR 纠错通用化。
2. RAG / SSE 仅在明确生产化需求时立项。

## 9. 整体完成度判断

- **业务功能**：演示主链完整，手动与 AI 两条路径都有；可支撑答辩第一、二幕。
- **AI 能力**：3 段共约 18.3 分钟音频可转写、5 场演示数据可追溯；未建立独立人工标注集，不能宣称真实会议准确率。
- **工程质量**：15 个测试类/120 用例、接口/UI/性能证据齐全；权限仍为演示级。
- **当前可演示性**：代码与演示资源就绪，但 8080 未启动；答辩前先 `./start.sh` 并做最小回归。

后续任何 Agent 不得把“已实现”自动写成“已验证通过”；验证结果只写进 [TESTING.md](TESTING.md)，进度只写进本文件，数字只写进 [FACTS.md](FACTS.md)。
