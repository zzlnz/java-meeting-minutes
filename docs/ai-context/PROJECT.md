# 项目概览（PROJECT）

> 快照日期：**2026-12-07**
> 项目根目录：**仓库根**（`git rev-parse --show-toplevel`）；本目录所有文档只用相对仓库根的路径，不写某台机器上的绝对路径。
> 本文件只回答“这个项目是什么、现在做到哪、核心链路怎么跑”。代码级细节见 [ARCHITECTURE.md](ARCHITECTURE.md)，数字口径见 [FACTS.md](FACTS.md)。

## 1. 项目名称与目标

- 名称：**会议智记 · Meeting AI Workspace**（Maven artifact：`meeting-ai`）。
- 定位：JavaEE 期末大作业「企业办公 2」——传统 SSM 业务底座 + 本地 AI 增强。
- 一句话目标：先把“建会议 → 写纪要 → 派待办 → 执行闭环”跑通，再用本地 AI 把“听录音、写纪要、抽待办”自动化。
- AI 的边界：只产出草稿和建议，不直接替人做业务决定；人工确认后才发布纪要、派发待办。

## 2. 解决什么问题

传统会议管理常见的三个断点：

1. 会议结束后没人写纪要，或者纪要只有一段无法检索的长文本；
2. 纪要里的“谁在什么时候做什么”没有被结构化，散落在正文里；
3. 待办没有“草稿/已派发/待接收/处理中/已完成”的清晰状态，容易重复派发或漏派。

本项目把这三段串成一条可演示的业务链：

```text
会议创建
  → 开始会议 / 结束会议（结束时间自动记录）
  → 上传录音或文字稿 / 网页录音
  → AI 生成纪要草稿（或手动写纪要）
  → 人工确认议题 / 决策 / 待办
  → 发布纪要
  → 待办草稿逐条或批量派发
  → 负责人接单 / 开始 / 完成
  → 站内信 + 审计留痕
```

## 3. 核心功能

| 模块 | 已实现能力 | 主要入口 |
|---|---|---|
| 组织架构 | 部门树、员工 CRUD、按部门筛选、停用/角色 | `/api/dept`、`/api/user` |
| 会议 | 新建/编辑/删除、六状态流转、地点、参会人、5 种会议模板 | `/api/meeting` |
| 会议时间 | 新建必填开始时间；结束时间不手填，点「结束会议」时记录实际时间 | `MeetingService.create/changeStatus` |
| 会议文件 | 多文件上传（音频/文字稿）、分类标签、Range 预览播放、文字稿预览、逐文件解析状态 | `/api/file` |
| 网页录音 | 会议开始/进行中可在浏览器录音，停止后上传为音频文件，结束后可一键整理 | `app.js startRecording/stopRecording` |
| 纪要 | 结构化手动编辑、AI 草稿、版本号、发布/只读、历史版本 | `/api/minutes` |
| 摘要辅助 | 手写摘要后点「AI 识别议题/决策/待办」，结果只填表单、不落库 | `POST /api/minutes/ai/extract` |
| 待办 | 手动/AI 来源、草稿/派发分离、单条/批量派发、改派、接单/开始/完成、逾期扫描、便签拖拽派发 | `/api/todo` |
| 站内信 | 派发/改派/逾期/纪要发布通知、未读数、已读 | `/api/notify` |
| 全局检索 | 会议标题、纪要、待办、转写全文四类结果，支持深链定位 | `/api/search` |
| 会议统计 | 按状态/日期统计会议数量（Web 组件演示） | `/api/statistics` |
| AI 任务 | 九状态任务机、进度轮询、失败重试、中间产物、调用日志、多文件批量归并 | `/api/ai/task`、`/api/file/*/parse` |
| 审计 | 关键操作写 `operation_log`，只读查询近期记录 | `/api/audit/recent` |
| 健康检查 | 应用、当前时间、数据库表数量 | `/api/health` |

## 4. 主要用户群体

这是课程演示系统，不是生产级多租户产品。当前角色只有三类：

| 角色 | 能做什么 | 不能做什么 |
|---|---|---|
| `ADMIN` | 管理组织架构；修改会议；编辑/发布纪要；确认派发待办；查看全局数据 | 不能替员工执行“接单/开始/完成” |
| `MANAGER` | 作为会议组织者发起会议、写纪要、确认自己创建的待办；作为负责人接收/执行任务 | 不能修改别人的会议；不能替别人接单/完成；不能确认别人创建的草稿 |
| `EMPLOYEE` | 作为参会人查看会议；作为负责人接单/开始/完成；查看自己的消息 | 不能管理会议/纪要；不能确认派发别人的草稿 |

身份现状（演示级，不是生产认证）：

- 登录：`AuthService` 校验账号 + BCrypt；`AuthController` 同时写 HttpSession（8 小时）与 HttpOnly Cookie。
- 前端仍把 `UserVO` 放 `localStorage` 的 `meetingUser`，刷新/换浏览器会丢登录态。
- `LoginInterceptor` 只拦截写请求，校验“身份存在且未停用”，不校验角色；身份可来自 Session，也可来自 `operatorId/userId/creatorId` 参数或 `X-Operator-Id` 头，仍可伪造。
- 角色校验散落在各 Service；`/api/search`、`/api/statistics` 和部分读接口没有数据范围隔离。

## 5. 技术栈与版本

| 层 | 选型 | 事实来源 |
|---|---|---|
| 后端框架 | Spring Boot `3.3.5` | `backend/pom.xml` |
| JDK | Java `17` | `backend/pom.xml` |
| ORM | MyBatis-Plus `3.5.7` | `backend/pom.xml` |
| 数据库 | MySQL `8.4`，库名 `meeting_ai`，13 张表 | `application.yml`、`db/schema.sql` |
| 密码哈希 | `spring-security-crypto` 的 BCrypt；未引入完整 Spring Security | `pom.xml`、`AuthService` |
| 会话 | HttpSession + HttpOnly Cookie（演示用），前端仍主要用 localStorage | `AuthController`、`app.js` |
| 前端 | 原生 HTML/CSS/JavaScript，单页应用，无 Vue/React/Element Plus、无构建步骤 | `backend/src/main/resources/static/` |
| ASR | 本地 `mlx-whisper`，模型 `mlx-community/whisper-large-v3-turbo` | `application.yml`、`asr/transcribe.py` |
| LLM | 默认本地 Ollama `qwen3.5:9b`，`format=json`、`temperature=0.1`、`num_ctx=16384`；可切任意 OpenAI 兼容云端端点，ADMIN 在前端保存后即时生效 | `application.yml`、`AiProperties`、`RuntimeLlmClient`、`AiLlmSettingsService` |
| 异步 | Spring `@Async` 线程池 + `ai_task` 状态机 + 前端 2 秒轮询 | `AsyncConfig`、`app.js` |
| 定时 | Spring `@Scheduled` 每天 09:00 扫描逾期待办；每 5 分钟回收超时 AI 任务 | `TodoScheduler`、`AiTaskScheduler` |
| 检索 | `JdbcTemplate` + SQL `LIKE`（会议/纪要/待办/文件），无全文索引 | `search/SearchService` |
| AOP | `ServiceTimingAspect` 统计 Service 耗时，≥200ms 记 WARN | `common/aop/` |
| 缓存/消息/向量库 | **均未使用**（无 Redis、无 MQ、无 RAG/向量库） | `pom.xml`、源码目录 |

## 6. 当前开发阶段

**功能交付完成，处于可继续开发期。** 会议/纪要/待办主链、测试与文档均已收尾；答辩材料已整体移出仓库，**不再是本仓库的同步对象**，改代码不要求同步改答辩件。当前重心是先建立可讲述性（见 [DECISIONS.md](DECISIONS.md) D-034），再做单点增强。

已实现且经过验证的主链：

- 会议创建/编辑、开始/结束、自动结束时间、地点清空、5 种模板；
- 手动纪要（摘要/议题/决策/待办）与发布、版本；
- 手写摘要后 AI 识别议题/决策/待办（不落库）；
- AI 录音转写 → 纪要草稿 → 待办草稿；多文件批量生成统一纪要；
- 待办确认派发、批量派发、改派、接单/开始/完成、便签拖拽派发；
- 网页录音、录音/文字稿预览、转写分句联动；
- 全局检索、工作台聚合、会议统计；
- 站内信、审计、Session/Cookie、原生 Servlet/Filter/Interceptor/Listener、AOP、枚举 Converter、全局数据绑定。

测试与证据：

- **15 个测试类、120 个用例**（107 单元 + 13 集成）；2026-12-05 `mvn test` 120/120（macOS）。换机复核见 [TESTING.md](TESTING.md) §4。
- 接口黑盒 114 项、Web 组件 14 项、UI 22 项（21 通过 + 1 Firefox 环境阻塞）、性能 5 场景。
- 详见 [TESTING.md](TESTING.md) 与 `../JAVA会议纪要-归档/docs/testing/测试报告.md`。

尚未具备的工程能力：

- 生产级认证/授权、部门数据范围隔离、CI、SSE、说话人分离、结果缓存；
- 前端仍是单文件 `app.js`，无模块化；
- 集成测试依赖本地 MySQL，换机/CI 需先准备数据库。

## 7. 核心业务不变量

后续 Agent 修改代码时必须先理解以下约束：

1. **结束时间唯一写入入口**：`MeetingService.changeStatus` 在 `ONGOING → FINISHED` 时写入 `endTime = LocalDateTime.now()`；创建/编辑表单不允许覆盖结束时间。
2. **AI 不直接改业务状态**：AI 流水线只写 `ai_task` / `ai_artifact` / `ai_call_log`；纪要、待办由 `MinutesService` / `TodoService` 落库。
3. **AI 待办必须人工确认**：AI 待办落 `source=AI`、`need_review=1`、`dispatch_status=DRAFT`；只有确认派发后才变 `DISPATCHED` 并发通知。
4. **派发状态与执行状态分离**：`dispatch_status` 回答“有没有确认派发”，`status` 回答“负责人做到哪一步”。
5. **摘要上限是 2000 字**：手动纪要、AI 摘要识别、AI 流水线归一化统一 2000。
6. **只读已发布纪要**：`confirm_status=PUBLISHED` 的纪要不能再 `PUT`，只能新建版本；`meeting.status=PUBLISHED` 后会议信息也不能再改。
7. **身份参数不是安全边界**：`userId` 等参数由前端传入，后端只按数据库用户和角色判断；演示项目不能当作生产认证。

## 8. 文档导航

| 文档 | 用途 |
|---|---|
| [FACTS.md](FACTS.md) | **数字基准**（文件/测试/表/接口/静态版本），检查脚本据此比对 |
| [DOC_SYNC.md](DOC_SYNC.md) | 文档同步映射表、收尾流程、常见漂移案例 |
| [ARCHITECTURE.md](ARCHITECTURE.md) | 目录、模块、接口、数据模型、前后端交互、关键实现 |
| [PROGRESS.md](PROGRESS.md) | 已完成/进行中/未实现、已知问题、当前数据与运行状态、下一步 |
| [DECISIONS.md](DECISIONS.md) | 技术选型、架构决策、已放弃方案、已知限制 |
| [TESTING.md](TESTING.md) | 测试环境、用例、通过/未通过/未验证、回归清单 |
| [AGENTS.md](AGENTS.md) | 后续 Agent 的修改规范、检查清单、禁止事项 |
| [GIT_WORKFLOW.md](../GIT_WORKFLOW.md) | 分支模型、提交信息格式、提交前检查、禁止提交内容 |
| `项目进度说明.md`（根目录） | 面向交接的最新全貌（2026-12-03），含交付物与 P0/P1 任务 |

## 9. 事实来源优先级

1. 当前工作区源码（`backend/src/main/java`、`backend/src/main/resources/static`）；
2. 当前数据库 `meeting_ai` 的实际表结构与数据；
3. `db/schema.sql`、`db/seed.sql`、`db/demo_dataset.sql`、`db/migration_*.sql`；
4. [FACTS.md](FACTS.md) 的数字口径；
5. 本目录上下文文档（FACTS/DOC_SYNC + 六份核心文档）；
6. `README.md`、`docs/架构图.md`、`docs/项目速览.md`、`项目进度说明.md` 等既有材料。

当文档与代码冲突时，**以代码和数据库为准**，并更新本目录与 [FACTS.md](FACTS.md)，不要沿用旧结论。
