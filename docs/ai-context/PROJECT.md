# 项目概览（PROJECT）

> 快照日期：2026-11-14
> 项目根目录：`/Users/zhanshuihua/Desktop/javaee期末大作业`
> 本文件只回答“这个项目是什么、现在做到哪、核心链路怎么跑”。代码级细节见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 1. 项目名称与目标

- 名称：**会议智记 · Meeting AI Workspace**（Maven artifact：`meeting-ai`）。
- 定位：JavaEE 期末大作业「企业办公 2」——传统会议业务底座 + 本地 AI 增强。
- 一句话目标：先把“建会议 → 写纪要 → 派待办 → 执行闭环”跑通，再用本地 AI 把“听录音、写纪要、抽待办”自动化。
- AI 的边界：只产出草稿和建议，不直接替人做业务决定；人工确认后才发布纪要、派发待办。

## 2. 解决什么问题

传统会议管理常见的三个断点是：

1. 会议结束后没人写纪要，或者纪要只有一段无法检索的长文本；
2. 纪要里的“谁在什么时候做什么”没有被结构化，散落在正文里；
3. 待办没有“草稿/已派发/待接收/处理中/已完成”的清晰状态，容易重复派发或漏派。

本项目把这三段串成一条可演示的业务链：

```text
会议创建
  → 开始会议 / 结束会议（结束时间自动记录）
  → 上传录音或文字稿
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
| 组织架构 | 部门树、员工 CRUD、按部门筛选 | `/api/dept`、`/api/user` |
| 会议 | 新建/编辑/删除、状态流转、地点、参会人、录音/文字稿上传 | `/api/meeting` |
| 会议时间 | 新建必填开始时间；结束时间不手填，点「结束会议」时记录实际时间 | `MeetingService.create` / `changeStatus` |
| 纪要 | 结构化手动编辑、AI 草稿、版本号、发布/只读、历史版本 | `/api/minutes` |
| 摘要辅助 | 手写摘要后点「AI 识别议题/决策/待办」，结果只填表单、不落库 | `POST /api/minutes/ai/extract` |
| 待办 | 手动/AI 来源、草稿/派发状态分离、单条/批量派发、改派、接单/开始/完成、逾期扫描 | `/api/todo` |
| 站内信 | 派发/改派/逾期/纪要发布通知、未读数、已读 | `/api/notify` |
| AI 任务 | 异步状态机、进度轮询、失败重试、中间产物、调用日志 | `/api/ai/task` |
| 审计 | 关键操作写 `operation_log`，只读查询近期记录 | `/api/audit/recent` |
| 健康检查 | 应用、当前时间、数据库表数量 | `/api/health` |

## 4. 主要用户群体

这是课程演示系统，不是生产级多租户产品。当前角色只有三类：

| 角色 | 能做什么 | 不能做什么 |
|---|---|---|
| `ADMIN` | 管理组织架构；修改会议；编辑/发布纪要；确认派发待办；查看全局数据 | 不能替员工执行“接单/开始/完成” |
| `MANAGER` | 作为会议组织者发起会议、写纪要、确认自己创建的待办；作为负责人接收/执行任务 | 不能修改别人的会议；不能替别人接单/完成；不能确认别人创建的草稿 |
| `EMPLOYEE` | 作为参会人查看会议；作为负责人接单/开始/完成；查看自己的消息 | 不能管理会议/纪要；不能确认派发别人的草稿 |

> 前端会把登录用户放在 `localStorage` 的 `meetingUser` 中；后端没有 Session/Token 校验，身份通过 `userId` / `operatorId` / `creatorId` 参数传入。权限是“课程演示级”，不能描述为生产安全模型。

## 5. 技术栈与版本

| 层 | 选型 | 事实来源 |
|---|---|---|
| 后端框架 | Spring Boot `3.3.5` | `backend/pom.xml` |
| JDK | Java `17` | `backend/pom.xml` |
| ORM | MyBatis-Plus `3.5.7` | `backend/pom.xml` |
| 数据库 | MySQL `8.4`，库名 `meeting_ai` | `application.yml`、当前数据库 |
| 密码哈希 | `spring-security-crypto` 的 BCrypt；未引入完整 Spring Security | `pom.xml`、`AuthService` |
| 前端 | 原生 HTML/CSS/JavaScript，单页应用，无 Vue/React/Element Plus、无构建步骤 | `backend/src/main/resources/static/` |
| ASR | 本地 `mlx-whisper`，模型 `mlx-community/whisper-large-v3-turbo` | `application.yml`、`asr/transcribe.py` |
| LLM | 本地 Ollama `qwen3.5:9b`，`format=json`、`temperature=0.1`、`num_ctx=16384` | `application.yml`、`LlmClient` |
| 异步 | Spring `@Async` 线程池 + `ai_task` 状态机 + 前端 2 秒轮询 | `AsyncConfig`、`app.js` |
| 定时 | Spring `@Scheduled` 每天 09:00 扫描逾期待办 | `TodoScheduler` |
| 缓存/消息/向量库 | **均未使用**（无 Redis、无 MQ、无 RAG/向量库） | `pom.xml`、源码目录 |

## 6. 当前开发阶段

**课程演示主链已跑通，处于“功能验收 + 文档收尾”阶段。**

已实现且经过手工验证的主链：

- 会议创建/编辑、开始/结束、自动结束时间、地点清空；
- 手动纪要（摘要/议题/决策/待办）与发布、版本；
- 手写摘要后 AI 识别议题/决策/待办（不落库）；
- AI 录音转写 → 纪要草稿 → 待办草稿；
- 待办确认派发、批量派发、改派、接单/开始/完成；
- 站内信与审计。

尚未具备的工程能力：

- Git 已于 2026-11-14 初始化，当前 `main` 分支；历史从该基线开始，之前改动不可追溯；
- `backend/src/test` 已有 9 个测试类、84 个用例，覆盖日期/人名/切块/会议/待办/纪要/AI 任务/文件/跨文件归并；Controller、Mapper、数据库层仍未覆盖；
- 没有生产级认证/授权、部门数据范围隔离、SSE、说话人分离、结果缓存。

> 最近一次检查（2026-11-14 21:56）：`backend/target/meeting-ai-0.0.1-SNAPSHOT.jar` 已重新构建，`localhost:8080` 正在监听，`/api/health` 返回 `code=0`、`db=13`。详见 [PROGRESS.md](PROGRESS.md)。

## 7. 核心业务不变量

后续 Agent 修改代码时必须先理解以下约束：

1. **结束时间唯一写入入口**：`MeetingService.changeStatus` 在 `ONGOING → FINISHED` 时写入 `endTime = LocalDateTime.now()`；创建/编辑表单不允许覆盖结束时间。
2. **AI 不直接改业务状态**：AI 流水线只写 `ai_task` / `ai_artifact` / `ai_call_log`；纪要、待办由 `MinutesService` / `TodoService` 落库。
3. **AI 待办必须人工确认**：AI 待办落 `source=AI`、`need_review=1`、`dispatch_status=DRAFT`；只有确认派发后才变 `DISPATCHED` 并发通知。
4. **派发状态与执行状态分离**：`dispatch_status` 回答“有没有确认派发”，`status` 回答“负责人做到哪一步”。
5. **摘要上限是 2000 字**：手动纪要、AI 摘要识别接口均限制 2000 字；AI 流水线内部归一化还会把摘要截到 300 字（现状，见 [DECISIONS.md](DECISIONS.md)）。
6. **只读已发布纪要**：`confirm_status=PUBLISHED` 的纪要不能再 `PUT`，只能新建版本；`meeting.status=PUBLISHED` 后会议信息也不能再改。
7. **身份参数不是安全边界**：`userId` 等参数由前端传入，后端只按数据库用户和角色判断；演示项目不能当作生产认证。

## 8. 文档导航

| 文档 | 用途 |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | 目录、模块、接口、数据模型、前后端交互、关键实现 |
| [PROGRESS.md](PROGRESS.md) | 已完成/进行中/未实现、已知 Bug、当前数据与运行状态、下一步 |
| [DECISIONS.md](DECISIONS.md) | 技术选型、架构决策、已放弃方案、已知限制 |
| [TESTING.md](TESTING.md) | 测试环境、手工用例、通过/未通过/未验证、回归清单 |
| [AGENTS.md](AGENTS.md) | 后续 Agent 的修改规范、检查清单、禁止事项 |
| [GIT_WORKFLOW.md](../GIT_WORKFLOW.md) | 分支模型、提交信息格式、提交前检查、禁止提交内容 |

## 9. 事实来源优先级

1. 当前源码（`backend/src/main/java`、`backend/src/main/resources/static`）；
2. 当前数据库 `meeting_ai` 的实际表结构与数据；
3. `db/schema.sql`、`db/seed.sql`、`db/reset_demo.sql`、`db/migration_dispatch.sql`；
4. 本目录六份文档；
5. `README.md`、`docs/架构图.md`、`答辩材料/03-答辩讲稿与问答.md` 等既有材料。

当文档与代码冲突时，**以代码和数据库为准**，并更新本目录，不要沿用旧结论。
