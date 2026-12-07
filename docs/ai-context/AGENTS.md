# Agent 开发规范（AGENTS）

> **所有后续 Agent 开始工作前，先读本文件，再读 [FACTS.md](FACTS.md) / [PROJECT.md](PROJECT.md) / [ARCHITECTURE.md](ARCHITECTURE.md) / [PROGRESS.md](PROGRESS.md) / [DECISIONS.md](DECISIONS.md) / [TESTING.md](TESTING.md) / [DOC_SYNC.md](DOC_SYNC.md)。**
> 当前快照：**2026-12-07**。代码是事实来源；文档是项目记忆；Git 是修改记录；测试是质量依据。
> 当前规模：**125 个主源码 Java 文件、15 个测试类、120 个用例、13 张表、18 个 MVC 注解类（15 个业务 RestController + 1 页面 Controller + 2 全局 Advice）、68 个方法级映射**；前端 `app.js` 约 4569 行，静态版本 `?v=20261208p1`。
> 数字口径以 [FACTS.md](FACTS.md) 为准；改完必须跑 `bash docs/ai-context/check-doc-drift.sh`。

## 1. 项目基本盘

- 根目录：**仓库根**（`git rev-parse --show-toplevel`），本文档一律用相对仓库根的路径，不写某台机器上的绝对路径。
- 后端：`backend/`（Spring Boot 3.3.5、Java 17、MyBatis-Plus 3.5.7、MySQL 8.4）
- 前端：`backend/src/main/resources/static/`（原生 HTML/CSS/JS，无构建）
- AI：`backend/src/main/java/com/zhanshuihua/meeting/ai/` + `backend/asr/transcribe.py`
- 数据库：`meeting_ai`（13 张表，无物理外键）
- 运行：`http://localhost:8080`；入口 `/index.html`（登录）、`/app.html`（工作台）、`/demo.html?account=`（演示切账号）
- 当前分支 `main`，HEAD `ff55840`（2026-12-07）；基线标签 `baseline-2026-12-05`（`0bf0226`）之后的改动已合入云端 LLM 与工作流 P0/P1 优化。工作区仍有答辩材料进行中的改动，不要回滚。
- 2026-12-07 检查：**8080 未监听**；启动用 `./start.sh`，状态用 `./start.sh status`，健康检查 `GET /api/health` 期望 `code=0`、`db=13`。
- 演示源文件副本已就位：`backend/uploads/demo_audio1~3.mp3`、`demo_note1~2.md`（5 个）。

## 2. 修改前必须做的事

1. 读本文件 + [FACTS.md](FACTS.md) + 相关上下文文档；不要只看聊天记录或旧 README。
2. 读要改的源码；确认真实方法签名、DTO、表字段。不要凭记忆构造 API/字段。
3. 检查数据库实际数据（只读）：`SHOW TABLES`、目标表 `SELECT`；不要假设种子数据就是当前数据。
4. 确认 Git 状态：`git status`、`git log --oneline -5`；修改前工作区可能已有别人的改动，不要覆盖/回滚。
5. 明确本次改动的“影响面”：会议状态、纪要版本、待办派发、通知、审计、前端缓存、文档数字。
6. 如果需求涉及删除/重置/清空数据，先让用户明确确认；不要用“清理测试数据”为理由删用户现有会议/待办。

## 3. 不能破坏的业务不变量

1. **结束时间只由「结束会议」写入**：`MeetingService.changeStatus` 的 `ONGOING → FINISHED` 写 `endTime=now()`；创建/编辑不允许覆盖。`MeetingForm.endTime` 是历史兼容字段，不要重新启用。
2. **AI 只产草稿**：AI 纪要 `confirm_status=DRAFT`；AI 待办 `source=AI`、`need_review=1`、`dispatch_status=DRAFT`。不得让 AI 直接 `PUBLISHED` 或 `DISPATCHED`。
3. **人工确认闸门**：只有 `TodoService.dispatch` / `batchDispatch` 能把 AI/手动草稿变 `DISPATCHED` 并发通知。
4. **派发/执行分离**：`dispatch_status` 与 `status` 不能合并；`dispatch` 只允许 `DRAFT`；`reassign` 只允许 `DISPATCHED`。
5. **执行动作归负责人**：`ACCEPTED/DOING/DONE` 只有 `assignee_id` 本人能操作；不要给经理加“代员工完成”的按钮。
6. **已发布纪要只读**：`confirm_status=PUBLISHED` 的 `PUT` 必须拒绝；只能新建版本。`meeting.status=PUBLISHED` 后会议信息不可改。
7. **摘要上限统一 2000 字**：手动保存、摘要 AI 识别、AI 流水线归一化都是 2000；不要再写“AI 截 300 字”。
8. **手动待办重存只清理同版本 `MANUAL+DRAFT`**；已派发/已完成不能被覆盖。
9. **通知幂等**：`user_id + type + biz_id` 只发一次；不要为了“再提醒”随意删掉幂等。
10. **数据库无外键**：删除顺序自己维护；不要假设级联。
11. **AI 引擎设置：API Key 只写不读，仅 ADMIN 可改**：`AiLlmSettingsService.assertAdmin` 校验角色；接口只返回掩码，明文只落本机 `~/.meeting-ai/llm-config.json`（POSIX 下 600）。不要把 Key 回显给前端、写进日志/文档，或放开给非 ADMIN 用户修改。

## 4. 代码风格与目录约定

### 4.1 Java 后端

- 包结构：`模块/controller`、`模块/service`、`模块/dto`、`模块/entity`、`模块/mapper`；新模块沿用现有小写包名。
- 依赖注入用 `@RequiredArgsConstructor` + `private final`；不要手写构造器。
- 实体用 Lombok `@Data` + `@TableName`；字段驼峰，数据库下划线由 MyBatis-Plus 映射。
- 查询用 `Wrappers.<Entity>lambdaQuery()`；分页用 `Page` + `PageResult.of`。
- Controller 只接收参数、调 Service、返回 `Result.ok(...)`；业务规则不要写在 Controller。
- 业务错误抛 `BizException(code, message)`；不要返回裸 `Map` 错误或 `ResponseEntity` 破坏统一返回。
- 写操作加 `@Transactional(rollbackFor = Exception.class)`；并发敏感更新用条件更新 + 行数判断（参考 `TodoService.dispatchInternal`）。
- 校验：DTO 用 `jakarta.validation` 注解 + Service 里补业务校验；不要只靠前端。
- 日志用 `@Slf4j`，不要 `System.out.println`；不要打印密码/Token/完整转写全文。
- 时间统一 `LocalDateTime`；接口 JSON 由 Jackson 配 `yyyy-MM-dd HH:mm:ss` + `Asia/Shanghai`。
- 不要引入新的重型依赖（Spring Security 全栈、Redis、MQ、前端框架）除非用户明确要求并评估影响。
- 新增 Web 组件（Servlet/Filter/Interceptor/Listener/AOP/Converter）时，注意它们在 `common/web/`、`common/aop/` 下已有示例；不要重复造一套。

### 4.2 前端

- 单文件 `app.js` 是 IIFE（约 4569 行），新增页面逻辑沿用现有函数/`state` 模式；不要在文件外 new 全局变量。
- 所有用户输入插入 HTML 前必须 `esc()`；不要直接拼 `innerHTML`。
- 请求统一走 `api(path, opts)`；不要另写 fetch 绕过错误处理。
- 时间输入默认值用 `localDateTimeValue()`；**禁止** `toISOString().slice(0,16)`（UTC 偏移 bug）。
- 按钮事件用 `data-act` + `onViewClick` 分发；新增动作要加 case，并处理错误 toast。
- 弹窗统一 `modal(title, bodyHtml, onOk, okText, hideCancel, extraFootHtml)`。
- 修改 `app.js` / `app.css` / `todo-sort.js` 后，同步改 `app.html`、`demo.html`、`index.html` 的 `?v=` 版本参数（三处必须一致），并更新 [FACTS.md](FACTS.md) 的 `static_version`。
- 改 JS 后必须 `node --check backend/src/main/resources/static/app.js`（以及 `todo-sort.js`）。
- 路由用 `location.hash` + `hashchange`；已有深链 `#meeting/{id}`，新页面不要绕过。

### 4.3 数据库

- 表结构变更必须同时改 `db/schema.sql` 和新增 `db/migration_*.sql`；不要只改实体。
- 新增字段要给默认值/可空性，考虑旧数据；不要直接删列。
- 索引按查询条件加；现有 `todo_item` 已有 `idx_dispatch_status/idx_assignee_status/idx_due_time/idx_meeting`。
- 没有外键；清理脚本要按子表→父表顺序，或明确 `SET FOREIGN_KEY_CHECKS=0`（仅限受控脚本）。
- 不要执行 `DELETE FROM meeting` / `DROP TABLE` / `TRUNCATE` 等破坏性操作，除非用户明确要求且确认范围。
- 不要写入密码、Token、API Key；`application.yml` 的数据库密码不要复制到文档/日志。
- 启动时的 `MeetingFileSchemaInitializer`、`BatchSchemaInitializer`、`SchemaUpgradeInitializer` 是幂等补表/补字段，失败只告警；改表结构时同步检查它们。

## 5. API 修改规范

1. 新增/修改接口必须更新 [ARCHITECTURE.md](ARCHITECTURE.md) 的 API 清单，并更新 [FACTS.md](FACTS.md) 的 `controllers/method_mappings`。
2. 身份参数要明确：`userId` / `operatorId` / `creatorId` 是演示身份；`LoginInterceptor` 只校验“身份存在且未停用”，不校验角色，不能当安全边界。
3. 返回结构保持 `Result<T>`；分页保持 `PageResult<T>`；不要改字段名而不改前端。
4. 业务错误用 `BizException`，但注意当前没有 `@ResponseStatus`，HTTP 可能仍是 200；前端按 `code` 判断。
5. 修改请求 DTO 时，检查前端 `body`、`app.js api()`、文档三处一致；旧字段（如 `MeetingForm.endTime`）不要静默删除，先做兼容评估。
6. 新增前端调用时，路径、参数名、HTTP 方法必须与 Controller 完全一致；不要凭记忆。
7. 搜索/统计类只读接口也要评估数据范围；当前 `/api/search` 没有按用户/部门过滤。

## 6. 测试要求

当前 **15 个测试类、120 个用例**：107 个单元（13 类）+ 13 个集成（2 类，真实 MySQL）。任何改动至少完成：

1. `cd backend && mvn -B test` 全部通过（期望 120/120；集成测试需要本地 `meeting_ai` 与 `application-local.yml`）；
2. `mvn -B -DskipTests package` 成功（或说明为何不能构建）；
3. `node --check backend/src/main/resources/static/app.js`（改前端时，另加 `todo-sort.js`）；
4. 启动服务后 `GET /api/health` 返回 `code=0`、`db=13`；
5. 按 [TESTING.md](TESTING.md) 第 7 节做对应模块的手工回归；
6. 涉及数据库的改动，查实际行验证，不只信接口返回；
7. 负向用例：越权/重复派发/已发布只读/非法状态流转至少各测一条。

不要把“代码看起来对”“编译通过”写成“测试通过”。测试结果写进 TESTING.md，带命令/响应/数据证据。集成测试类级事务回滚，但仍要确认没有残留数据。

## 7. Git 规范

完整规范见 [`docs/GIT_WORKFLOW.md`](../GIT_WORKFLOW.md)。

- 不要改历史、不要 `push --force`、不要擅自建远端。
- 分支：`main` 保持可演示；功能分支 `feat/<short-name>`；修复 `fix/<short-name>`；文档 `docs/<short-name>`；维护 `chore/<short-name>`。
- 提交信息：`<type>(<scope>): <summary>`，例如 `feat(minutes): 支持摘要 AI 识别`、`fix(meeting): 结束时间使用本地时区`。
- 提交前：构建 + `node --check`（改前端）+ 相关手工回归 + `bash docs/ai-context/check-doc-drift.sh`。
- 不提交 `backend/application-local.yml`、`db/create_user.local.sql`、`backend/uploads/`、`target/`、数据库密码、Token。
- `application.yml` 只保留 `${DB_PASSWORD:}` 占位；本地密码放 `backend/application-local.yml`（已忽略）。
- 回滚优先 `git revert`；未提交改动用 `git diff` 确认后 `git restore`；不要用删除/覆盖文件来“回滚”。
- 提交前检查 `git diff --cached`，确认没有把临时/敏感内容带进去。

## 8. 文档维护（硬规则）

每次完成任务后，按 [DOC_SYNC.md](DOC_SYNC.md) 的映射表更新受影响文档，并执行：

```bash
bash docs/ai-context/check-doc-drift.sh
```

必须 PASS 才算完成。数字变化先改 [FACTS.md](FACTS.md)，再改叙述文档；不要只改一边。

| 变化 | 更新 |
|---|---|
| 类/包数量、测试数量、表数量、Controller/映射数量、静态版本 | [FACTS.md](FACTS.md) |
| 功能完成/状态变化 | [PROGRESS.md](PROGRESS.md) |
| 目录/模块/接口/表/前后端链路 | [ARCHITECTURE.md](ARCHITECTURE.md) |
| 技术选型/方案改变/放弃方案 | [DECISIONS.md](DECISIONS.md) |
| 新增测试/测试结果/失败 | [TESTING.md](TESTING.md) |
| 开发规范/禁止事项 | 本文件 |
| 项目定位/用户/技术栈/阶段 | [PROJECT.md](PROJECT.md) |
| 文档同步流程本身 | [DOC_SYNC.md](DOC_SYNC.md) |

文档要求：

- 重要文件写真实路径；
- 区分“已实现/已验证/计划中”；
- 不确定标“待确认”；
- 不复制密码/Token/API Key；
- 删除过时/重复信息，但保留关键历史决策（标“历史/已废弃”）；
- 文档与代码冲突时，以代码为准并修正文档。

## 9. 禁止擅自修改的内容

- 不要为了“整理”而删除/重命名用户已有会议、纪要、待办、通知、审计数据。
- 不要修改已发布纪要的内容（业务上应新建版本）。
- 不要移除 `MeetingForm.endTime` 兼容字段而不做迁移评估。
- 不要改变 `meeting.status` / `todo_item.status` / `dispatch_status` 的枚举语义；新增状态必须同步前端 `MEETING_STATUS/TODO_STATUS/todoDisplay`、状态机、文档、测试。
- 不要绕过 `TodoService.dispatch` 直接给 AI 待办发通知/改 `DISPATCHED`。
- 不要在前端用 `localStorage` 存密码、Token 或敏感信息；当前只存 `UserVO`，这是演示级。
- 不要提交 `backend/uploads/` 的录音、`target/` 构建产物、数据库密码。
- 不要删除 `backend/uploads/demo_*` 的 5 个演示源文件副本；它们是 `db/demo_dataset.sql` 的配套资源。
- 不要在没有确认的情况下清理演示会议/待办；当前演示库是 5 场会议的标准态。

## 10. 遇到不确定问题怎么处理

1. 先在代码/数据库/本目录文档中找证据；不要靠猜。
2. 如果代码与旧文档冲突：以代码为准，在对应文档标注“旧文档不一致”，不要按旧文档改代码。
3. 如果需求涉及产品取舍（摘要长度、权限模型、数据清理、是否上 Git）：先问用户，不擅自拍板。
4. 如果发现潜在破坏性操作（删数据、改状态、清空表、覆盖已发布纪要）：先停下来说明影响，等确认。
5. 如果服务未启动/端口占用/数据库连不上：先修环境或报告，不要伪造接口通过。
6. 如果构建失败：读错误、修根因；不要用 `-DskipTests` 掩盖测试失败。
7. 如果 AI 失败：优先保证手动业务链可用；不要为了“AI 成功”伪造纪要/待办。
8. 如果文档数字对不上：先跑 `check-doc-drift.sh`，按输出定位；不要手改一个数字了事。

## 11. 交接清单（任务结束时）

- [ ] 修改了哪些文件（真实路径）
- [ ] 是否触碰业务不变量（会议时间/纪要发布/待办派发/AI 闸门）
- [ ] 构建、JS 语法、健康检查结果
- [ ] 手工回归了哪些用例（对应 TESTING ID）
- [ ] 数据库是否变更（schema + migration）
- [ ] `bash docs/ai-context/check-doc-drift.sh` 是否 PASS
- [ ] 是否需要更新 FACTS/PROGRESS/ARCHITECTURE/DECISIONS/TESTING/PROJECT/DOC_SYNC
- [ ] 是否有未解决风险/待确认项
- [ ] 是否清理了临时数据（只清理自己创建的；保留用户数据）
- [ ] 是否误把“计划”写成“已完成”

## 12. 快速定位

| 想改 | 去这里 |
|---|---|
| 会议创建/编辑/开始/结束/地点/模板 | `meeting/service/MeetingService.java`、`meeting/dto/MeetingForm.java`、`static/app.js openMeetingModal/renderDetail` |
| 纪要编辑/发布/版本/手动待办 | `minutes/service/MinutesService.java`、`minutes/dto/MinutesForm.java`、`static/app.js openMinutesModal/saveMinutes` |
| 摘要 AI 识别 | `minutes/service/MinutesSummaryAiService.java`、`ai/pipeline/PromptTemplates.java`、`static/app.js #aiExtract` |
| 待办派发/改派/状态 | `todo/service/TodoService.java`、`todo/controller/TodoController.java`、`static/app.js todoActions/openDispatchModal` |
| AI 任务/转写/抽取/批量 | `ai/service/AiTaskRunner.java`、`ai/pipeline/*`、`ai/asr/*`、`ai/llm/LlmClient.java` |
| AI 引擎设置（本地/云端切换） | `ai/service/AiLlmSettingsService.java`、`ai/llm/RuntimeLlmClient.java`、`ai/controller/AiSettingsController.java`、`static/app.js` AI 设置面板 |
| 会议文件/预览/批量生成 | `file/service/FileService.java`、`file/controller/FileController.java`、`static/app.js renderFilesCard/previewFile` |
| 全局检索 | `search/SearchService.java`、`static/app.js openSearchPalette` |
| 会议统计 | `statistics/controller/StatisticsController.java`、`statistics/mapper/StatisticsMapper.java` |
| 登录/Session/拦截器 | `auth/AuthController.java`、`common/web/LoginInterceptor.java`、`common/web/WebConfig.java` |
| 通知/审计 | `notify/service/NotifyService.java`、`common/AuditService.java` |
| 数据库 | `db/schema.sql`、`db/migration_*.sql`、`db/demo_dataset.sql`、`db/reset_demo.sql` |
| 前端样式/布局 | `static/app.css`、`static/app.html`、`static/todo-sort.js` |
| 文档同步/数字口径 | `docs/ai-context/FACTS.md`、`DOC_SYNC.md`、`check-doc-drift.sh` |

> 本文件是“操作规范”，不是需求文档；需求变更先落到 PROJECT/PROGRESS，再改代码。
