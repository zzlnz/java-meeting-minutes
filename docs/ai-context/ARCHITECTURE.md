# 系统架构（ARCHITECTURE）

> 快照日期：2026-11-14
> 事实来源：当前源码、`db/schema.sql`、当前 `meeting_ai` 数据库。
> 与旧文档冲突时，以本文件所列代码路径与实际表结构为准。

## 1. 目录结构（只列关键路径）

```text
javaee期末大作业/
├── backend/
│   ├── pom.xml                         Spring Boot 3.3.5 / Java 17 / MyBatis-Plus 3.5.7
│   ├── asr/transcribe.py               mlx-whisper 转写脚本
│   ├── src/main/java/com/zhanshuihua/meeting/
│   │   ├── MeetingAiApplication.java   启动类：@EnableAsync、@EnableScheduling、Mapper 扫描
│   │   ├── auth/                       BCrypt 登录（无 Session/Token）
│   │   ├── org/                        部门树、员工 CRUD
│   │   ├── meeting/                    会议、参会人、上传、状态流转
│   │   ├── minutes/                    纪要、版本、手动待办、摘要 AI 识别
│   │   ├── todo/                       待办、派发/改派/状态、逾期扫描
│   │   ├── notify/                     站内信
│   │   ├── ai/                         AI 任务、流水线、LLM/ASR 适配、追踪
│   │   ├── common/                     Result/PageResult/BizException/审计/分页/异步
│   │   └── health/                     /api/health
│   ├── src/main/resources/
│   │   ├── application.yml             端口、数据源、上传目录、AI 参数
│   │   └── static/                     前端单页
│   │       ├── index.html              登录页
│   │       ├── demo.html               一键演示登录
│   │       ├── app.html                工作台壳
│   │       ├── app.js                  全部页面逻辑（约 1719 行）
│   │       └── app.css                 全部样式（约 455 行）
│   ├── target/meeting-ai-0.0.1-SNAPSHOT.jar
│   └── uploads/                        运行期上传文件（相对 backend 工作目录）
├── db/
│   ├── schema.sql                      13 张表
│   ├── seed.sql                        6 部门 + 6 员工（基线种子）
│   ├── reset_demo.sql                  清业务数据，保留部门和员工
│   └── migration_dispatch.sql          待办派发字段迁移
├── docs/                               现有材料 + ai-context
├── assets/                             演示素材（会议录音、选题 PDF）
├── artifacts/                          生成的 PPT 工程（本地保留，不入库）
├── 答辩材料/                           答辩报告、图、PPT 指令
├── 会议智记-答辩PPT-B/                 最终答辩 PPT（原样保留）
└── start.sh                            启动脚本（另有 .command/.bat/.ps1）
```

Java 源文件共 81 个（`find backend/src/main/java -name '*.java' | wc -l`）。Git 已于 2026-11-14 初始化（`main` 分支）；没有 `backend/src/test` 测试源码。

### 1.1 全部 Java 文件清单（按包）

```text
MeetingAiApplication.java

ai/
  asr/MockTranscribeService.java
  asr/TranscribeService.java
  asr/WhisperTranscribeService.java
  config/AiProperties.java
  controller/AiTaskController.java
  dto/AiTaskVO.java
  entity/AiArtifact.java
  entity/AiCallLog.java
  entity/AiTask.java
  llm/LlmClient.java
  mapper/AiArtifactMapper.java
  mapper/AiCallLogMapper.java
  mapper/AiTaskMapper.java
  pipeline/AiMinutesJson.java
  pipeline/AssigneeResolver.java
  pipeline/DateResolver.java
  pipeline/MinutesPipeline.java
  pipeline/NormalizedMinutes.java
  pipeline/PromptTemplates.java
  pipeline/TextChunker.java
  pipeline/TodoDraft.java
  pipeline/TranscriptCorrector.java
  pipeline/UserRef.java
  service/AiTaskRunner.java
  service/AiTaskService.java
  service/AiTraceService.java

auth/
  AuthController.java
  AuthService.java

common/
  AsyncConfig.java
  AuditController.java
  AuditService.java
  BizException.java
  GlobalExceptionHandler.java
  MybatisPlusConfig.java
  OperationLog.java
  PageResult.java
  Result.java
  mapper/OperationLogMapper.java

health/
  HealthController.java

meeting/
  controller/MeetingController.java
  dto/MeetingForm.java
  dto/MeetingVO.java
  entity/Meeting.java
  entity/MeetingParticipant.java
  mapper/MeetingMapper.java
  mapper/MeetingParticipantMapper.java
  service/MeetingService.java

minutes/
  controller/MinutesController.java
  dto/MinutesAiExtractForm.java
  dto/MinutesExtractResult.java
  dto/MinutesExtractTodo.java
  dto/MinutesForm.java
  entity/MeetingMinutes.java
  mapper/MeetingMinutesMapper.java
  service/MinutesService.java
  service/MinutesSummaryAiService.java

notify/
  controller/NotifyController.java
  entity/NotifyMessage.java
  mapper/NotifyMessageMapper.java
  service/NotifyService.java

org/
  controller/DeptController.java
  controller/UserController.java
  dto/DeptForm.java
  dto/DeptTreeVO.java
  dto/UserForm.java
  dto/UserVO.java
  entity/SysDept.java
  entity/SysUser.java
  mapper/SysDeptMapper.java
  mapper/SysUserMapper.java
  service/DeptService.java
  service/UserService.java

todo/
  controller/TodoController.java
  dto/TodoDispatchForm.java
  dto/TodoForm.java
  dto/TodoVO.java
  entity/TodoItem.java
  job/TodoScheduler.java
  mapper/TodoItemMapper.java
  service/TodoService.java
```

### 1.2 非核心/待确认的根目录内容

根目录还存在以下**不属于当前主链**的文件/目录，来源与用途未在代码/文档中说明，后续 Agent **不要删除或覆盖**：

- `文档/`（空目录，2026-11-13 创建）；
- `{{pkgetc}}/`（疑似环境/临时目录）；
- `asr_test.txt`、`demo.txt`、`meeting.txt`（临时文本，可能是早期 ASR/演示草稿）；
- `backend/uploads/`（运行期上传文件，可能含用户录音，禁止清空）；
- `.DS_Store`（macOS 文件，忽略）。


## 2. 分层与依赖

```mermaid
flowchart LR
    B[浏览器<br/>原生 HTML/CSS/JS] -->|HTTP JSON / multipart| C[Controller 层]
    C --> S[业务 Service 层]
    S --> M[MyBatis-Plus Mapper]
    M --> DB[(MySQL meeting_ai)]
    C --> A[AiTaskRunner<br/>@Async]
    A --> T[TranscribeService]
    T --> P[Python + mlx-whisper]
    A --> PL[MinutesPipeline]
    PL --> L[LlmClient]
    L --> O[Ollama qwen3.5:9b]
    A --> TR[(ai_task / ai_artifact / ai_call_log)]
    S --> N[NotifyService / AuditService]
    N --> DB
```

边界原则：

- Controller 只做参数接收和 `Result` 包装，业务判断在 Service。
- AI 编排层不直接改纪要/待办业务状态；由 `MinutesService.saveAiDraft()`、`TodoService.createAiTodos()` 落库。
- 所有前端请求走 JSON；统一返回体是 `{"code":0,"message":"ok","data":...}`。
- 业务异常由 `GlobalExceptionHandler` 转成 `Result.fail(code, message)`；由于没有 `@ResponseStatus`，**业务失败通常仍以 HTTP 200 返回**，前端需要判断 `json.code !== 0`，不能只看 HTTP 状态码。

## 3. 后端模块职责

| 包 | 主要类 | 职责 | 修改时的爆炸半径 |
|---|---|---|---|
| `auth` | `AuthController`、`AuthService` | 账号/密码 BCrypt 校验，返回 `UserVO` | 登录页、前端 `meetingUser`、所有依赖 `user.id` 的接口 |
| `org` | `DeptController`、`UserController`、`DeptService`、`UserService` | 部门树、员工 CRUD、角色规范化 | 会议参会人、AI 人名白名单、待办负责人下拉 |
| `meeting` | `MeetingController`、`MeetingService`、`MeetingForm/MeetingVO` | 会议 CRUD、参会人、状态机、上传、结束时间 | 会议详情、AI 任务前置条件、纪要/待办关联 |
| `minutes` | `MinutesController`、`MinutesService`、`MinutesSummaryAiService` | 纪要版本、手动待办同步、发布、摘要 AI 识别 | 会议状态、待办草稿、站内信、审计 |
| `todo` | `TodoController`、`TodoService`、`TodoScheduler` | 待办分页/详情/创建、派发/改派/状态、逾期扫描 | 待办中心、会议详情确认区、站内信、审计 |
| `notify` | `NotifyController`、`NotifyService` | 站内信发送、列表、未读、已读 | 消息中心、待办派发、纪要发布 |
| `ai` | `AiTaskController`、`AiTaskService`、`AiTaskRunner`、`MinutesPipeline`、`LlmClient`、`WhisperTranscribeService` | 异步任务、转写、切块、抽取、归并、归一化、追踪 | 纪要草稿、AI 待办、`ai_*` 表；改动会影响演示第二幕 |
| `common` | `Result`、`PageResult`、`BizException`、`GlobalExceptionHandler`、`AuditService`、`AsyncConfig`、`MybatisPlusConfig` | 统一返回、分页、异常、审计、线程池 | 所有 Controller；改返回结构会打断前端 |
| `health` | `HealthController` | 应用 + DB 连通性 | 部署/演示自检 |

关键类路径：

- `backend/src/main/java/com/zhanshuihua/meeting/meeting/service/MeetingService.java`
- `backend/src/main/java/com/zhanshuihua/meeting/minutes/service/MinutesService.java`
- `backend/src/main/java/com/zhanshuihua/meeting/minutes/service/MinutesSummaryAiService.java`
- `backend/src/main/java/com/zhanshuihua/meeting/todo/service/TodoService.java`
- `backend/src/main/java/com/zhanshuihua/meeting/ai/service/AiTaskRunner.java`
- `backend/src/main/java/com/zhanshuihua/meeting/ai/pipeline/MinutesPipeline.java`
- `backend/src/main/java/com/zhanshuihua/meeting/ai/pipeline/PromptTemplates.java`
- `backend/src/main/resources/static/app.js`

## 4. 前端结构与交互

### 4.1 页面入口

| 文件 | 作用 | 说明 |
|---|---|---|
| `static/index.html` | 账号/密码登录 | 登录成功写 `localStorage.meetingUser`，跳 `/app.html` |
| `static/demo.html` | 演示模式 | `?account=<演示账号>` 可直接登录（默认账号见 README，不在本文档记录凭据） |
| `static/app.html` | 工作台壳 | 左侧导航：会议管理 / 待办中心 / 组织架构 / 消息中心；`app.css?v=20261114a`、`app.js?v=20261114a` |
| `static/app.js` | 全部页面逻辑 | IIFE；无模块化、无构建工具 |
| `static/app.css` | 全部样式 | 包含 `.form-hint`、`.meta-sub`、编辑器、固定底栏等 |

### 4.2 单页路由

`app.js` 通过 `location.hash` 和 `state.view` 切换：

| hash / view | 渲染函数 | 内容 |
|---|---|---|
| `#home` | `renderHome()` | 工作台：待我处理、我发起的待确认、会议下一步 |
| `#meetings` | `renderMeetings()` | 会议列表（最多 50 条，按开始时间倒序；支持状态筛选与标题搜索） |
| `#meeting/{id}` | `openMeeting(id)` + `renderDetail()` | 会议信息、纪要、待办确认、转写全文 |
| `#todos` | `renderTodos()` | 待办中心三页签：待我处理 / 我发起的 / 全部（ADMIN/MANAGER） |
| `#org` | `renderOrg()` | 部门树 + 员工表 |
| `#notify` | `renderNotify()` | 消息中心 |

详情页内的弹窗不靠 hash 路由，而是通过 `modal()` / `closeModal()` 动态插入 `#modalRoot`。

### 4.3 前端关键约定

- `api(path, opts)` 统一 `fetch`，自动 JSON 化 body，并判断 `json.code !== 0`。
- 所有 HTML 插值都走 `esc()`，避免把用户输入直接拼进 DOM。
- `fmt()` 把后端时间显示到分钟；`dt()` 把 `datetime-local` 的值转换为 `yyyy-MM-dd HH:mm:ss`。
- `localDateTimeValue()` 使用浏览器本地时间生成 `datetime-local` 默认值；不能用 `toISOString().slice(0,16)`（会得到 UTC，曾导致 `08:12` 被显示成 `00:12`）。
- `toLocalInput()` 把后端时间转为输入框值；`meetingTimeRange()`、`meetingEndText()`、`meetingDurationText()` 负责列表/详情的时长展示。
- `canEditMeeting(m)`：`ADMIN` 或会议组织者，且会议不是 `PUBLISHED`。
- `canEditMinutes(m, minutes)`：`ADMIN`、会议组织者、或纪要创建人；已发布纪要只读。
- 页面按钮通过 `data-act` + `#view` 事件委托 `onViewClick()` 分发。
- `nextAction(m, minutes)` 是详情页与工作台共用的“下一步”唯一主按钮来源，无权限时返回 `null`。
- 危险动作（结束/取消会议、发布纪要、取消待办）统一走 `confirmDanger()` 二次确认；写操作按钮在请求期间禁用。
- 错误统一经 `friendlyError()` 转成「原因 + 下一步」文案。
- 静态资源版本参数只存在于 `app.html` 的 `<link>/<script>`；更新 `app.js`/`app.css` 后要同步改版本号，避免浏览器使用缓存旧脚本。

### 4.4 核心交互链路

1. **会议**：列表/工作台 → 详情 → `openMeetingModal()` 统一新建/编辑。
   - 新建不显示结束时间字段，只显示提示“结束时间不用填写：点「结束会议」时会自动记录实际结束时间”。
   - 创建成功后直接进入该会议详情，不再停留列表。
   - 详情页由 `nextAction(m, minutes)` 计算唯一主按钮（开始/结束/生成/发布/新建版本），其余操作收进「更多操作」。
   - 编辑入口只在 `canEditMeeting(m)` 时出现；提交 `PUT /api/meeting/{id}?userId=`。
2. **手动纪要**：`openMinutesModal(mode)` 形成统一编辑器。
   - `mode='new'`：首次手动写纪要，或已发布后新建版本；
   - `mode='edit'`：编辑当前草稿；
   - 摘要、议题、决策、待办四块；底部固定「仅保存草稿 / 取消 / 保存并发布」；
   - `saveMinutes(mode, publishNow)` 收集表单，`POST` 或 `PUT /api/minutes`。
3. **AI 识别摘要**：编辑器的「AI 识别议题/决策/待办」按钮调用 `POST /api/minutes/ai/extract?userId=`，返回结果只填表单，不落库；已有内容会先 `window.confirm` 提示替换。
4. **AI 生成纪要**：详情页上传录音/文字稿后，若会议已结束自动 `POST /api/ai/task?meetingId=`；未结束时只保存素材并提示结束后自动生成。前端使用**全局任务中心**：`trackTask()` 把任务放进 `state.tasks`（Map），全局只保留一个 2 秒轮询器 `pollTrackedTasks()`，切页面/路由不会清掉任务；右下角 `#taskDock` 展示进度，任务完成/失败后保留结果卡片，点击可回到对应会议。进入详情时 `GET /api/ai/task/latest?meetingId=` 恢复该会议的进行中/失败状态；页面刷新时 `GET /api/ai/task/running` 恢复所有执行中任务。
4.1 **多文件批量生成**：文件卡片勾选/全选 → `GET /api/file/batch-precheck` 预检 → `POST /api/file/batch-parse` 创建批次。`AiTaskRunner` 逐文件执行“转写/读取 → 切块 → 抽取 → 文件级归并”，写入 `ai_batch_item.extract_json`；全部文件完成后调用 `MinutesPipeline.mergeFiles` 跨文件归并，再归一化、落一份 `meeting_minutes` 草稿。任务状态 `SUCCESS / PARTIAL_SUCCESS / FAILED`，批次计数写入 `ai_task.batch_*`，逐文件状态通过 `AiTaskVO.items` 回传，前端 `syncFileCard` 实时更新文件卡片。
5. **待办派发**：工作台「我发起的待确认」、会议详情「待办确认」、待办中心「我发起的」共用 `openDispatchModal(todoId)`；确认后 `POST /api/todo/{id}/dispatch?operatorId=`。批量走 `POST /api/todo/dispatch-batch?operatorId=`。
6. **待办执行**：待办中心默认落「待我处理」；`todoActions(t)` 根据当前用户和状态只生成一个主按钮（接单/开始/完成/改派/确认派发），取消等次要操作收进行内「更多」。

## 5. 数据库模型

### 5.1 表清单（当前实际 13 张）

| 表 | 作用 | 关键约束/索引 |
|---|---|---|
| `sys_dept` | 部门树 | `parent_id` 逻辑父级；`idx_parent` |
| `sys_user` | 员工 | `uk_account(account)`；`idx_dept`；密码为 BCrypt |
| `meeting` | 会议 | `start_time NOT NULL`、`end_time NULL`、`location varchar(128)`；`idx_organizer/status/start_time` |
| `meeting_file` | 会议文件（录音/文字稿） | `category AUDIO/TEXT`、`parse_status UPLOADED/PARSING/SUCCESS/FAILED`、`tags`、`task_no`；`idx_meeting/category/parse_status/task_no` |
| `meeting_participant` | 参会人 | `uk_meeting_user(meeting_id,user_id)` |
| `meeting_minutes` | 纪要版本 | `uk_meeting_version(meeting_id,version)`；`summary TEXT`、`topics/decisions LONGTEXT`（JSON 字符串） |
| `todo_item` | 待办 | `dispatch_status`、`dispatched_at`、`dispatcher_id`、`minutes_id`；`idx_assignee_status`、`idx_dispatch_status`、`idx_due_time`、`idx_meeting` |
| `notify_message` | 站内信 | `type`、`biz_type`、`biz_id`、`read_flag`；`idx_user_read` |
| `ai_task` | AI 任务状态机 | `uk_task_no`；`idx_biz`、`idx_status`；批量字段 `batch_total/batch_succeeded/batch_failed/current_file` |
| `ai_batch_item` | 批量任务文件明细 | `batch_task_no + file_id` 唯一；记录逐文件状态、进度、错误和 `extract_json`；`idx_batch`、`idx_file` |
| `ai_artifact` | AI 中间产物 | `task_id`、`stage`、`payload LONGTEXT`；`idx_task_stage` |
| `ai_call_log` | LLM 调用日志 | `prompt/response LONGTEXT`、token、延迟、成功标记 |
| `operation_log` | 操作审计 | `module/action/biz_id/detail`；`idx_module_biz` |

数据库**没有外键约束**（`db/schema.sql` 中没有 `FOREIGN KEY`），表之间是逻辑关联；清理数据时必须按业务顺序处理，不能依赖数据库级联。

### 5.2 关系图

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : "dept_id"
    sys_user ||--o{ meeting : "organizer_id"
    meeting ||--o{ meeting_participant : "meeting_id"
    sys_user ||--o{ meeting_participant : "user_id"
    meeting ||--o{ meeting_minutes : "meeting_id"
    meeting ||--o{ todo_item : "meeting_id"
    meeting_minutes ||--o{ todo_item : "minutes_id"
    sys_user ||--o{ todo_item : "assignee_id / creator_id / dispatcher_id"
    sys_user ||--o{ notify_message : "user_id"
    meeting ||--o{ ai_task : "biz_id（逻辑关联）"
    ai_task ||--o{ ai_artifact : "task_id"
    ai_task ||--o{ ai_call_log : "task_id"
```

### 5.3 字段级要点

- `meeting.start_time`：`NOT NULL`；新建必须提供。
- `meeting.end_time`：可空；只在 `changeStatus` 的 `FINISHED` 分支写入。
- `meeting.location`：`varchar(128)`；空字符串在 Service 中 `trimToNull` 后存 `NULL`。
- `meeting_minutes.summary`：`TEXT`；应用层手动/AI 识别限制 2000 字，AI 流水线归一化截 300 字。
- `meeting_minutes.topics` / `decisions`：存 JSON 数组字符串，不是 MySQL `JSON` 类型；前端 `parseList()` 解析。
- `todo_item.content`：`varchar(500)`；AI 和手动都截/校验 500。
- `todo_item.source`：`AI` / `MANUAL`；`need_review`：AI 草稿为 1，手动默认 0。
- `todo_item.dispatch_status`：`DRAFT` / `DISPATCHED`；`dispatchInternal` 派发时把 `need_review` 清 0。
- `meeting_participant` 与 `meeting_minutes` 的唯一键决定不能重复插入同一参会人/同一版本。

## 6. API 清单

> 统一前缀 `/api`；除特别说明外，返回 `Result<T>`。
> 身份参数不是服务端认证，详见第 8 节。

### 6.1 认证与健康

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `POST` | `/api/auth/login` | `{account,password}` | BCrypt 登录，返回 `UserVO` |
| `GET` | `/api/health` | — | 应用名、当前时间、`meeting_ai` 表数量 |

### 6.2 组织架构

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/dept/tree` | 内存拼部门树 |
| `POST` | `/api/dept` | 新建部门 |
| `PUT` | `/api/dept/{id}` | 编辑部门 |
| `DELETE` | `/api/dept/{id}` | 有子部门/员工时拒绝 |
| `GET` | `/api/user/page` | 分页，支持 `deptId`、`keyword` |
| `GET` | `/api/user/{id}` | 员工详情 |
| `POST` | `/api/user` | 新建员工；未传密码时由 Service 生成默认值（具体值不写入文档） |
| `PUT` | `/api/user/{id}` | 编辑员工 |
| `DELETE` | `/api/user/{id}` | 删除员工 |

### 6.3 会议

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `GET` | `/api/meeting/page` | `page,size,status,keyword,deptId` | 会议分页，按开始时间倒序 |
| `GET` | `/api/meeting/{id}` | — | 详情（含参会人、录音/转写标记） |
| `POST` | `/api/meeting` | `MeetingForm`；可选 query `organizerId` | 创建；`endTime` 被强制置 `NULL`，状态 `DRAFT` |
| `PUT` | `/api/meeting/{id}?userId=` | `MeetingForm` | 编辑；ADMIN/组织者；`PUBLISHED` 禁止；结束时间忽略 |
| `DELETE` | `/api/meeting/{id}?operatorId=` | — | 仅 `DRAFT` / `CANCELLED`；ADMIN/组织者 |
| `POST` | `/api/meeting/{id}/status?status=&operatorId=` | `status` | 状态机流转；ADMIN/组织者 |
| `POST` | `/api/meeting/{id}/upload` | multipart `file` | mp3/m4a/wav/aac/amr/txt；txt 直接写 `transcript` |
| `GET` | `/api/meeting/{id}/transcript` | — | 单独返回转写全文，避免列表携带大字段 |

### 6.4 纪要

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `GET` | `/api/minutes/{id}` | — | 纪要详情 |
| `GET` | `/api/minutes/meeting/{meetingId}/latest` | — | 最新版本（按 version 倒序 limit 1） |
| `GET` | `/api/minutes/meeting/{meetingId}/versions` | — | 所有版本倒序 |
| `POST` | `/api/minutes/ai/extract?userId=` | `{meetingId,summary}` | 只根据摘要生成 `topics/decisions/todos`，不落库 |
| `POST` | `/api/minutes?userId=` | `MinutesForm` | 手动创建；可 `publishNow=true` |
| `PUT` | `/api/minutes/{id}?userId=` | `MinutesForm` | 编辑草稿；发布版拒绝 |
| `POST` | `/api/minutes/{id}/publish?userId=` | — | 发布；要求摘要非空；通知组织者+参会人 |

### 6.5 待办

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `GET` | `/api/todo/page` | `page,size,assigneeId,status,dispatchStatus,meetingId,creatorId,keyword,viewerId` | 传 `viewerId` 时普通员工只看本人相关（负责人/创建人/派发人），ADMIN/MANAGER 全量；不传不过滤 |
| `GET` | `/api/todo/summary?userId=` | — | `draft/draftMine/pending/doing/done/overdue/total` |
| `GET` | `/api/todo/{id}` | — | 详情 |
| `POST` | `/api/todo?creatorId=` | `TodoForm` | `dispatchNow=true` 时插入后立即派发 |
| `PUT` | `/api/todo/{id}?operatorId=` | `TodoForm` | 更新；ADMIN/创建人/派发人 |
| `DELETE` | `/api/todo/{id}?operatorId=` | — | 只有 `PENDING/CANCELLED` 可删；ADMIN/创建人/派发人 |
| `POST` | `/api/todo/{id}/dispatch?operatorId=` | `{assigneeId,dueTime}` | 仅 `DRAFT`；创建人/ADMIN 可确认 |
| `POST` | `/api/todo/{id}/reassign?operatorId=` | `{assigneeId,dueTime}` | 已派发可改派，重置 `PENDING` |
| `POST` | `/api/todo/dispatch-batch?operatorId=` | `[{id,assigneeId,dueTime}]` | 批量确认派发 |
| `POST` | `/api/todo/{id}/status?status=&operatorId=` | — | 接单/开始/完成/取消，按角色校验 |
| `POST` | `/api/todo/scan-overdue` | — | 手动触发逾期扫描 |

### 6.6 消息与审计

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/notify/list?userId=&readFlag=&limit=` | 当前用户站内信，倒序 |
| `GET` | `/api/notify/unread-count?userId=` | 未读数 |
| `POST` | `/api/notify/{id}/read?userId=` | 标记单条已读 |
| `POST` | `/api/notify/read-all?userId=` | 全部已读 |
| `GET` | `/api/audit/recent?limit=` | 最近操作日志，最多 200 条 |

### 6.7 AI 任务

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/ai/task?meetingId=` | 要求已有 `audioPath` 或 `transcript`；同会议不能有运行中任务；返回 `taskNo` |
| `GET` | `/api/ai/task/latest?meetingId=` | 最近一次任务，用于刷新后恢复进度；无任务返回 `null` |
| `GET` | `/api/ai/task/running` | 所有执行中的任务（含会议标题），页面刷新后恢复全局任务中心 |
| `GET` | `/api/ai/task/{taskNo}` | 轮询状态/进度/错误/耗时 |
| `POST` | `/api/ai/task/{taskNo}/retry` | 只有 `FAILED` 可重试；批量任务会重置文件明细后重跑 |

批量任务状态额外支持 `PARTIAL_SUCCESS`（部分文件失败但已生成草稿）；`AiTaskVO` 带 `batchTotal/batchSucceeded/batchFailed/currentFile/items`，供 Dock 与文件卡片展示。

`AiTaskScheduler` 每 5 分钟回收 `updated_at` 超过 30 分钟无进展的任务，置 `FAILED` 并同步 `meeting_file.parse_status`；批量任务只标记未成功的文件明细和文件，不覆盖已成功文件。

### 6.8 会议文件

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/file/page?meetingId=&category=&tag=&keyword=` | 文件列表，支持分类、标签、文件名检索 |
| `POST` | `/api/file/upload?meetingId=&uploadedBy=` | 批量上传 `files[]`；mp3/m4a/wav/aac/amr/txt，txt ≤2MB |
| `PUT` | `/api/file/{id}?operatorId=` | 修改标签（≤5 个）与分类 |
| `DELETE` | `/api/file/{id}?operatorId=` | 删除记录与磁盘文件 |
| `POST` | `/api/file/batch-delete?operatorId=` | 批量删除 |
| `POST` | `/api/file/{id}/parse?operatorId=` | 以该文件为输入创建 AI 任务，回写 `meeting.audio_path/transcript` |
| `GET` | `/api/file/batch-precheck?meetingId=&fileIds=&operatorId=` | 批量生成前预检：文件数/大小/音频时长/预计耗时/不可用原因/限制提示 |
| `POST` | `/api/file/batch-parse?meetingId=&operatorId=` | 请求体 `{"fileIds":[1,2]}`；创建一个批次任务 + 每文件明细，事务提交后异步执行 |
| `GET` | `/api/file/{id}/preview` | 录音在线播放；支持 `Range`，返回 `206 Partial Content`，可直接给 `<audio>` 使用 |
| `GET` | `/api/file/{id}/text` | 文字稿内容：`TEXT` 读磁盘文件，`AUDIO` 返回该文件自己的转写（兼容旧的会议级转写） |

前端文件列表的文件名与「预览」按钮会打开非全屏 `.preview-modal`：录音展示 `<audio controls>` + 文字稿，纯文字稿只展示文本；支持右上角 ×、底部关闭和点击遮罩关闭，关闭时 `pause()` 音频并移除 Esc 监听。

权限：ADMIN、会议组织者或上传人。启动时 `MeetingFileSchemaInitializer` 执行幂等建表，失败只告警。
解析任务由 `AiTaskService.trigger` 在当前事务提交后触发，避免异步线程读不到 `ai_task` 记录。
前端组织架构支持员工编辑（部门/角色/状态/重置密码）、部门编辑（名称/上级/负责人/排序）与删除确认。

## 7. 关键业务流程

### 7.1 会议状态机

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> ONGOING
    DRAFT --> CANCELLED
    ONGOING --> FINISHED
    ONGOING --> CANCELLED
    FINISHED --> MINUTES_PENDING
    FINISHED --> PUBLISHED
    FINISHED --> CANCELLED
    MINUTES_PENDING --> PUBLISHED
    PUBLISHED --> [*]
    CANCELLED --> [*]
```

实现要点：

- 合法流转表写死在 `MeetingService.TRANSITIONS`；越权流转抛业务异常。
- `FINISHED` 分支写 `endTime=LocalDateTime.now()`；这是结束时间的唯一正常写入点。
- `ONGOING` 分支在“当前时间早于 startTime”时把 `startTime` 改为当前时间，避免提前开始时结束时间早于开始。
- `FINISHED` 分支若当前时间早于 startTime，也会修正 startTime，再写 endTime。
- `meeting_minutes` 发布时 `markPublished` 会把会议直接置为 `PUBLISHED`。
- `MeetingService.applyTranscript` 只写转写文本，不推进会议状态；上传录音不等于结束会议。
- `markMinutesPending` 只允许 `FINISHED → MINUTES_PENDING`；其他状态保持原状。
- 结束会议时若已存在 `DRAFT` 纪要，直接置为 `MINUTES_PENDING`，少一次点击。
- `MinutesService.publish` 会校验会议状态：`CANCELLED`、`DRAFT`、`ONGOING` 均拒绝发布。

### 7.2 纪要版本与手动待办

- 每次新建都是新 `version`，由 `nextVersion()` 取同会议最大版本 +1。
- `createManual`：校验权限 → 校验摘要（必填、≤2000）→ 清洗 `topics/decisions` JSON → 插入纪要 → `syncManualTodos`。
- `syncManualTodos`：先删除同一 `minutesId` 下 `source=MANUAL&dispatch_status=DRAFT` 的旧草稿，再逐条 `TodoService.create`；已派发/已完成不动。
- 首次手动纪要（会议尚无已发布版本）只在会议 `FINISHED` 时推进到 `MINUTES_PENDING`；未结束会议只落纪要草稿，状态不变。已有正式版本时，新草稿不把会议打回。
- `publish`：检查摘要非空、权限 → 置 `confirm_status=PUBLISHED`、`published_by/published_at` → `markPublished` → 给组织者和参会人发 `MINUTES_PUBLISHED` 站内信（幂等：同一 user+type+bizId 只发一次）。
- 已发布版本的 `PUT` 返回错误；前端只能“新建纪要版本”。

### 7.3 AI 五段流水线

```mermaid
sequenceDiagram
    participant U as 用户
    participant API as AiTaskController
    participant R as AiTaskRunner
    participant ASR as TranscribeService
    participant P as MinutesPipeline
    participant LLM as LlmClient
    participant DB as MySQL

    U->>API: POST /api/ai/task?meetingId=
    API->>DB: ai_task QUEUED
    R->>DB: TRANSCRIBING 10%
    alt 已有 transcript
        R->>R: 直接复用
    else 有音频
        R->>ASR: ffmpeg → 16k wav → whisper
        ASR-->>R: transcript
    end
    R->>R: TranscriptCorrector 术语纠错
    R->>DB: SEGMENTING 20%
    R->>P: TextChunker 切块（1200/100）
    loop 每块
        R->>P: extract()
        P->>LLM: /api/chat format=json
        LLM-->>P: AiMinutesJson
        P->>DB: ai_call_log / ai_artifact
    end
    R->>P: merge()（失败本地合并）
    R->>P: normalize()
    P->>P: 人名白名单 + quote 校验 + 日期换算 + 去重 + 置信度
    P->>DB: saveAiDraft / createAiTodos
    R->>DB: SUCCESS 100%
```

`ai_task.status`：`QUEUED → TRANSCRIBING → SEGMENTING → EXTRACTING → MERGING → NORMALIZING → SUCCESS`；任一步异常 → `FAILED`，可重试。

规则兜底：

- `TranscriptCorrector`：内置“登录健全→登录鉴权、连条→联调、代办模块→待办模块、测试用力→测试用例、皇5→王五”等词表。
- `DateResolver`：模型只输出 `dueText`；代码以会议 `startTime`（为空则 `now`）为基准，换算今天/明天/后天/本周X/下周X/下下周X/X月X日/月底等，默认时间 18:00。
- `AssigneeResolver`：负责人必须在参会人+组织者白名单；quote 含姓名直接采信；quote 不含但全文出现则采信并标记复核；全文没有则置空；模型没给姓名时用 25 字上下文 + “姓名+标点”兜底。
- `MinutesPipeline`：对议题按标题去重、对决策按去标点内容去重、对摘要截 300 字、对待办内容去重并计算置信度（0.3–0.95）。

### 7.4 AI 待办与手动待办

| 项 | AI 待办 | 手动待办 |
|---|---|---|
| 落库入口 | `TodoService.createAiTodos` | `MinutesService.syncManualTodos` → `TodoService.create` |
| `source` | `AI` | `MANUAL` |
| `need_review` | `1` | `0` |
| 初始 `dispatch_status` | `DRAFT` | `DRAFT` |
| `creator_id` | 会议组织者 ID（缺失回退 1） | 当前操作人 |
| 派发条件 | 人工确认后 `dispatch` | 人工确认后 `dispatch` |
| 删除/覆盖 | 重新生成不会自动清理旧 AI 待办 | 同一纪要版本重存会清理旧的 `MANUAL+DRAFT` |

### 7.5 待办状态机

```mermaid
stateDiagram-v2
    [*] --> PENDING: 派发时
    PENDING --> ACCEPTED: 负责人接单
    ACCEPTED --> DOING: 负责人开始
    DOING --> DONE: 负责人完成
    PENDING --> OVERDUE: 逾期扫描
    ACCEPTED --> OVERDUE
    DOING --> OVERDUE
    OVERDUE --> DOING: 负责人开始
    OVERDUE --> DONE: 负责人完成
    PENDING --> CANCELLED
    ACCEPTED --> CANCELLED
    DOING --> CANCELLED
    DONE --> [*]
    CANCELLED --> [*]
```

`dispatch_status` 与 `status` 是两条维度：

- `DRAFT`：草稿，尚未人工确认；不通知负责人；
- `DISPATCHED` + `PENDING`：已通知、待接单；
- `DISPATCHED` + `ACCEPTED/DOING/DONE/OVERDUE`：执行过程；
- `dispatch` 只允许 `DRAFT`，重复派发返回 409，提示改用“改派”；
- `reassign` 只允许 `DISPATCHED`，会重置为 `PENDING` 并通知新旧负责人；
- `scanOverdue` 只扫 `DISPATCHED` 且状态为 `PENDING/ACCEPTED/DOING` 且 `due_time < now`；
- `dispatch-batch` 对每条逐项校验，中途失败会由事务回滚（方法带 `@Transactional`）。

### 7.6 通知、审计、定时

- `NotifyService.send` 幂等键：`user_id + type + biz_id`；相同业务对象的同类消息只发一次。
- `AuditService.record` 写 `operation_log`；主要动作：会议/纪要/待办创建、派发、改派、状态变更、发布。
- `TodoScheduler` 每天 09:00 调 `scanOverdue`；演示也可手动 `POST /api/todo/scan-overdue`。
- AI 专用线程池 `aiExecutor`：核心 2、最大 4、队列 20、`CallerRunsPolicy`；避免模型调用占满 Tomcat 线程。

## 8. 权限与身份现状（重要）

| 场景 | 代码行为 | 风险/说明 |
|---|---|---|
| 登录 | `AuthService` 仅校验账号 + BCrypt 密码；没有 Session/Token | 前端把 `UserVO` 存 `localStorage`；刷新/换浏览器会丢登录态 |
| 请求身份 | `userId` / `operatorId` / `creatorId` 由前端 query/body 传入 | 可伪造；不是服务端认证 |
| 会议编辑 | `MeetingService.update` 校验 ADMIN/组织者 | 唯一有较完整服务端校验的会议写操作 |
| 会议删除/状态 | `MeetingController.delete` / `changeStatus` 无 `userId` 参数 | 任何调用者可直接改状态/删草稿或取消会议 |
| 纪要 | `MinutesService.checkManagePermission`：ADMIN/组织者/纪要创建人 | 手动创建时 `createdBy` 传 null，因此创建人只靠组织者/ADMIN |
| 待办派发 | `checkConfirmPermission`：ADMIN 或 `creatorId` 本人 | 注释写“组织者/管理员”，实际是创建人；不能仅凭组织者身份确认别人的草稿 |
| 待办改派/取消 | `checkManagePermission`：ADMIN/创建人/派发人 | 普通 MANAGER 不是创建人/派发人则 403 |
| 待办接单/开始/完成 | 仅 `assigneeId` 本人；取消还允许 ADMIN/创建人/派发人 | 不允许经理替员工执行 |
| 待办更新/删除 | `TodoController.update/delete` 无权限参数 | 任意调用者可改/删符合状态条件的待办 |
| 用户/部门 | `UserController`/`DeptController` 无角色校验 | 任意调用者可 CRUD（课程演示风险） |
| AI 任务 | `AiTaskController.create` 无用户校验 | 任意会议只要已有录音/文字稿即可发起 |
| 纪要 AI 识别 | `assertCanExtract` 与编辑当前纪要权限一致 | 需要 ADMIN/组织者/纪要创建人 |

结论：**这是课程演示级权限，不是生产级认证/授权。** 写文档、做答辩时必须明确说明，不能宣称“已实现完整权限系统”。

## 9. 配置文件与部署

### 9.1 `application.yml` 关键项（不复制敏感值）

| 配置 | 值/说明 |
|---|---|
| `server.port` | `8080` |
| `spring.datasource.url` | `jdbc:mysql://localhost:3306/meeting_ai?...serverTimezone=Asia/Shanghai...` |
| `spring.datasource.username` | `meeting`（密码不写入文档） |
| `spring.servlet.multipart.max-file-size` | `200MB` |
| `spring.jackson.date-format` | `yyyy-MM-dd HH:mm:ss` |
| `spring.jackson.time-zone` | `Asia/Shanghai` |
| `meeting.upload-dir` | `./uploads`（相对后端启动目录） |
| `ai.enabled` | `true` |
| `ai.asr.provider` | `whisper`（可选 `mock`） |
| `ai.asr.python` | `${HOME}/asr-env/bin/python` |
| `ai.asr.script` | `./asr/transcribe.py` |
| `ai.asr.model` | `mlx-community/whisper-large-v3-turbo` |
| `ai.asr.language` | `zh` |
| `ai.asr.timeout-seconds` | `600` |
| `ai.llm.base-url` | `http://127.0.0.1:11434` |
| `ai.llm.model` | `qwen3.5:9b` |
| `ai.llm.timeout-seconds` | `300` |
| `ai.llm.num-ctx` | `16384` |
| `ai.llm.temperature` | `0.1` |
| `ai.llm.chunk-size` / `chunk-overlap` | `1200` / `100` |
| `mybatis-plus.configuration.map-underscore-to-camel-case` | `true` |
| `mybatis-plus.global-config.db-config.logic-delete-field` | `deleted`（当前表没有 `deleted` 字段，逻辑删除未实际使用） |

### 9.2 部署视图

```mermaid
flowchart LR
    Browser[浏览器] -->|HTTP :8080| Boot[Spring Boot jar]
    Boot --> MySQL[(MySQL 8.4 :3306 / meeting_ai)]
    Boot -->|HTTP :11434| Ollama[Ollama qwen3.5:9b]
    Boot -->|ProcessBuilder| Py[Python + mlx-whisper]
    Py --> Whisper[(whisper-large-v3-turbo)]
    Boot --> Uploads[(backend/uploads)]
```

启动方式：

```bash
cd backend
mvn -DskipTests package
java -jar target/meeting-ai-0.0.1-SNAPSHOT.jar
# 或从项目根目录：./start.sh
```

`start.sh` 会检查 MySQL/Ollama、必要时构建，然后启动 jar；它不会杀掉已有 8080 进程。

## 10. “改哪里”速查

| 需求 | 首选修改位置 | 连带检查 |
|---|---|---|
| 会议字段/状态/结束时间 | `meeting/service/MeetingService.java`、`MeetingForm.java`、`app.js openMeetingModal/renderDetail` | `db/schema.sql`、`MeetingController`、`docs/ai-context` |
| 纪要结构/发布规则 | `minutes/service/MinutesService.java`、`MinutesForm.java`、`app.js openMinutesModal` | 会议状态、待办同步、通知、版本唯一键 |
| 摘要 AI 识别 | `minutes/service/MinutesSummaryAiService.java`、`PromptTemplates.summaryExtractSystem` | `MinutesController.extract`、权限、2000 字限制、前端 `aiExtract` |
| 待办派发/权限 | `todo/service/TodoService.java`、`TodoController.java`、`app.js todoActions` | `todo_item` 字段、站内信、审计、页签查询 |
| AI 流水线 | `ai/service/AiTaskRunner.java`、`ai/pipeline/*`、`PromptTemplates` | `ai_task` 状态、`ai_artifact`、纪要/待办落库 |
| 前端整体布局 | `static/app.js`、`static/app.css`、`static/app.html` | 静态版本参数、`node --check`、浏览器缓存 |
| 数据库 | `db/schema.sql` + 新 migration 脚本 | 现有数据迁移、`reset_demo.sql`、实体字段 |

## 11. 架构已知限制

- Git 历史从 2026-11-14 基线开始，无法追溯基线之前“为什么改”；无自动化测试。
- 无数据库外键；删除顺序、孤儿数据靠应用逻辑和脚本维护。
- 登录无 Session/Token；身份参数可伪造。
- 会议/待办/用户/部门多处缺少服务端权限校验。
- `AI` 流水线只支持“转写文本 → 摘要/议题/决策/待办”，无说话人分离、无 RAG/向量检索、无缓存。
- 前端全部逻辑集中在 1719 行 `app.js`，无模块化；大改时容易引入全局状态耦合。
- `meeting_minutes.topics/decisions` 用字符串存 JSON，查询/统计能力弱。
- AI 流水线摘要固定截 300 字，与手动 2000 字不一致。
