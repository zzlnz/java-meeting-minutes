# 系统架构（ARCHITECTURE）

> 快照日期：**2026-12-07**
> 事实来源：当前工作区源码、`db/schema.sql`、当前 `meeting_ai` 数据库。
> 与旧文档冲突时，以本文件所列代码路径与实际表结构为准；数字口径见 [FACTS.md](FACTS.md)。

## 1. 目录结构

```text
<仓库根>/
├── backend/
│   ├── pom.xml                         Spring Boot 3.3.5 / Java 17 / MyBatis-Plus 3.5.7
│   ├── asr/transcribe.py               mlx-whisper 转写脚本
│   ├── src/main/java/com/zhanshuihua/meeting/
│   │   ├── MeetingAiApplication.java   启动类：@EnableAsync、@EnableScheduling、@ServletComponentScan、Mapper 扫描
│   │   ├── auth/                       BCrypt 登录 + Session/Cookie
│   │   ├── org/                        部门树、员工 CRUD
│   │   ├── meeting/                    会议、参会人、模板、状态机、上传
│   │   ├── file/                       会议文件、预览、批量预检/解析
│   │   ├── minutes/                    纪要、版本、手动待办、摘要 AI 识别
│   │   ├── todo/                       待办、派发/改派/状态、逾期扫描
│   │   ├── notify/                     站内信
│   │   ├── ai/                         AI 任务、流水线、LLM 双后端（Ollama/云端）与运行时设置、ASR 适配、追踪
│   │   ├── search/                     跨会议检索（JdbcTemplate）
│   │   ├── statistics/                 会议统计（Web 组件演示）
│   │   ├── common/                     Result/PageResult/BizException/审计/分页/异步
│   │   ├── common/web/                 Filter/Interceptor/Listener/Servlet/页面跳转
│   │   ├── common/aop/                 Service 耗时/异常监控切面
│   │   └── health/                     /api/health
│   ├── src/main/resources/
│   │   ├── application.yml             端口、数据源、上传目录、AI 参数
│   │   ├── mapper/MeetingMapper.xml    会议分页动态 SQL
│   │   └── static/                     前端单页
│   │       ├── index.html              登录页
│   │       ├── demo.html               一键演示登录
│   │       ├── app.html                工作台壳
│   │       ├── app.js                  全部页面逻辑（约 4569 行）
│   │       ├── app.css                 全部样式（约 3180 行）
│   │       └── todo-sort.js            待办排序纯函数（浏览器 + Node 共用）
│   ├── src/test/java/                  15 个测试类、120 个用例
│   ├── target/                         构建产物（不提交）
│   └── uploads/                        运行期上传文件（不提交；含 5 个演示副本）
├── db/
│   ├── schema.sql                      13 张表
│   ├── seed.sql                        部门/员工基线种子
│   ├── demo_dataset.sql                标准演示态（5 场会议）
│   ├── reset_demo.sql                  清业务数据，保留组织架构
│   └── migration_*.sql                 历史增量迁移
├── docs/                               架构、评测、ai-context、testing（仅剩指针）、reference、design-templates
├──（答辩材料与答辩演示 HTML 源文件已移出仓库，在仓库同级 `../答辩材料/`、`../会议智记-答辩演示HTML源文件/`）
├── 会议音频1/2/3.mp3、会议笔记1/2.md    5 场演示会议的源文件
├── start.sh / start.command / start.bat / start.ps1
├── README.md
└── 项目进度说明.md                     2026-12-03 交接全貌
```

> 不再逐文件维护 120+ 类清单（容易漂移）。需要时执行：
> `find backend/src/main/java -name '*.java' | sort`；当前数量以 [FACTS.md](FACTS.md) 为准。

### 1.1 包与关键类

| 包 | 关键类 | 说明 |
|---|---|---|
| `auth` | `AuthController`、`AuthService` | BCrypt 登录；Session + Cookie；`/api/auth/session` |
| `org` | `DeptController`、`UserController`、`DeptService`、`UserService` | 部门树、员工 CRUD；写操作仅 ADMIN |
| `meeting` | `MeetingController`、`MeetingService`、`Meeting`、`MeetingStatus` | 会议状态机、模板、参会人、上传、结束时间 |
| `file` | `FileController`、`FileService`、`MeetingFile` | 多文件、标签、预览（Range）、批量预检/解析 |
| `minutes` | `MinutesController`、`MinutesService`、`MinutesSummaryAiService` | 纪要版本、发布、手动待办、摘要 AI |
| `todo` | `TodoController`、`TodoService`、`TodoScheduler` | 派发/改派/执行、逾期扫描 |
| `notify` | `NotifyController`、`NotifyService` | 站内信、幂等 |
| `ai` | `AiTaskController`、`AiSettingsController`、`AiStatusController`、`AiTaskService`、`AiTaskRunner`、`MinutesPipeline`、`LlmClient`（`RuntimeLlmClient` → `OllamaLlmClient` / `OpenAiCompatLlmClient`）、`AiLlmSettingsService`、`WhisperTranscribeService` | 异步任务、转写、切块、抽取、归并、归一化；本地/云端 LLM 运行时切换 |
| `search` | `SearchController`、`SearchService` | 会议/纪要/待办/文件 LIKE 检索 |
| `statistics` | `StatisticsController`、`StatisticsMapper` | 按状态/日期统计；`@DateTimeFormat`、`@ModelAttribute`、枚举 Converter 演示 |
| `common` | `Result`、`PageResult`、`BizException`、`GlobalExceptionHandler`、`AuditService`、`AsyncConfig`、`MybatisPlusConfig`、`GlobalBindingConfig`、`MeetingStatusConverter` | 统一返回、异常、审计、线程池、绑定/转换 |
| `common/web` | `RequestTraceFilter`、`LoginInterceptor`、`WebConfig`、`PageController`、`LegacyPingServlet`、`StartupBanner` | traceId、写请求身份、redirect/forward、原生 Servlet、Listener |
| `common/aop` | `ServiceTimingAspect` | Service 耗时/异常监控（只日志，不改数据） |
| `health` | `HealthController` | 应用 + DB 连通性 |

## 2. 分层与依赖

```mermaid
flowchart LR
    B[浏览器<br/>原生 HTML/CSS/JS] -->|HTTP JSON / multipart| C[Controller 层]
    C --> S[业务 Service 层]
    S --> M[MyBatis-Plus Mapper]
    M --> DB[(MySQL meeting_ai<br/>13 张表)]
    C --> A[AiTaskRunner<br/>@Async]
    A --> T[TranscribeService]
    T --> P[Python + mlx-whisper]
    A --> PL[MinutesPipeline]
    PL --> L[LlmClient]
    L --> O[Ollama qwen3.5:9b<br/>或 OpenAI 兼容云端]
    A --> TR[(ai_task / ai_batch_item / ai_artifact / ai_call_log)]
    S --> N[NotifyService / AuditService]
    N --> DB
    C --> SE[SearchService<br/>JdbcTemplate]
    SE --> DB
```

边界原则：

- Controller 只做参数接收和 `Result` 包装，业务判断在 Service。
- AI 编排层不直接改纪要/待办业务状态；由 `MinutesService.saveAiDraft()`、`TodoService.createAiTodos()` 落库。
- 所有前端请求走 JSON；统一返回体是 `{"code":0,"message":"ok","data":...}`。
- 业务异常由 `GlobalExceptionHandler` 转成 `Result.fail(code, message)`；由于没有 `@ResponseStatus`，**业务失败通常仍以 HTTP 200 返回**，前端需要判断 `json.code !== 0`。
- `LoginInterceptor` 只做“身份存在/未停用”校验，不替代 Service 里的角色校验。

## 3. 后端模块职责

| 包 | 职责 | 修改时的爆炸半径 |
|---|---|---|
| `auth` | 账号/密码 BCrypt 校验，写 Session/Cookie，返回 `UserVO` | 登录页、前端 `meetingUser`、所有依赖 `user.id` 的接口 |
| `org` | 部门树、员工 CRUD、角色规范化 | 会议参会人、AI 人名白名单、待办负责人下拉 |
| `meeting` | 会议 CRUD、模板、参会人、状态机、上传、结束时间 | 会议详情、AI 任务前置条件、纪要/待办关联 |
| `file` | 多文件上传、标签、预览、批量预检/解析、解析状态 | 会议详情文件卡片、AI 任务、批量纪要 |
| `minutes` | 纪要版本、手动待办同步、发布、摘要 AI 识别 | 会议状态、待办草稿、站内信、审计 |
| `todo` | 待办分页/详情/创建、派发/改派/状态、逾期扫描 | 待办中心、会议详情确认区、站内信、审计 |
| `notify` | 站内信发送、列表、未读、已读 | 消息中心、待办派发、纪要发布 |
| `ai` | 异步任务、转写、切块、抽取、归并、归一化、批量、追踪 | 纪要草稿、AI 待办、`ai_*` 表；影响演示第二幕 |
| `search` | 会议/纪要/待办/文件四类检索 | 全局搜索面板；无数据范围过滤 |
| `statistics` | 会议状态/日期统计 | 仅接口，无前端页面；课程 Web 组件演示 |
| `common` | 统一返回、分页、异常、审计、线程池、数据绑定、枚举转换 | 所有 Controller；改返回结构会打断前端 |
| `common/web` | traceId、登录拦截、redirect/forward、原生 Servlet、Listener | 所有 `/api/**` 写请求、课程组件演示 |
| `common/aop` | Service 耗时/异常日志 | 无业务数据影响 |
| `health` | 应用 + DB 连通性 | 部署/演示自检 |

## 4. 前端结构与交互

### 4.1 页面入口

| 文件 | 作用 | 说明 |
|---|---|---|
| `static/index.html` | 账号/密码登录 | 登录成功写 `localStorage.meetingUser`，跳 `/app.html` |
| `static/demo.html` | 演示模式 | `?account=<演示账号>` 可直接登录 |
| `static/app.html` | 工作台壳 | 左侧导航：工作台 / 会议管理 / 待办中心 / 组织架构 / 消息中心；`?v=20261205p7` |
| `static/app.js` | 全部页面逻辑 | IIFE；无模块化、无构建工具 |
| `static/app.css` | 全部样式 | 会议纪要纸风格、响应式、便签墙 |
| `static/todo-sort.js` | 待办排序纯函数 | 浏览器 + Node 单元测试共用 |

### 4.2 单页路由与全局组件

`app.js` 通过 `location.hash` + `hashchange` 切换：

| hash / view | 渲染函数 | 内容 |
|---|---|---|
| `#home` | `renderHome()` | 工作台：今日会议、待我处理、我发起的待确认、会议下一步 |
| `#meetings` | `renderMeetings()` | 会议列表（状态筛选、标题搜索、按开始时间倒序） |
| `#meeting/{id}` | `openMeeting(id)` + `renderDetail()` | 会议信息、文件、纪要、待办确认、转写全文 |
| `#todos` | `renderTodos()` | 待办中心：待我处理 / 我发起的 / 全部；便签墙 + 列表 |
| `#org` | `renderOrg()` | 部门树 + 员工表 |
| `#notify` | `renderNotify()` | 消息中心 |

全局组件：

- `#taskDock`：AI 任务 Dock，跨路由常驻；`state.tasks` Map + 单轮询器。
- `#recBar`：网页录音条（计时/暂停/停止）。
- `#searchPalette`：全局检索（`⌘K` / 搜索按钮），调用 `/api/search`。
- `#modalRoot` / `#toastRoot`：弹窗与提示。

### 4.3 前端关键约定

- `api(path, opts)` 统一 `fetch`，自动 JSON 化 body，并判断 `json.code !== 0`。
- 所有 HTML 插值都走 `esc()`，避免把用户输入直接拼进 DOM。
- `fmt()` 把后端时间显示到分钟；`dt()` 把 `datetime-local` 的值转换为 `yyyy-MM-dd HH:mm:ss`。
- `localDateTimeValue()` 使用浏览器本地时间生成默认值；不能用 `toISOString().slice(0,16)`。
- `canEditMeeting(m)`：`ADMIN` 或会议组织者，且会议不是 `PUBLISHED`。
- `canEditMinutes(m, minutes)`：`ADMIN`、会议组织者、或纪要创建人；已发布纪要只读。
- 按钮通过 `data-act` + `#view` 事件委托 `onViewClick()` 分发。
- `nextAction(m, minutes)` 是详情页与工作台共用的“下一步”唯一主按钮来源。
- 危险动作统一走 `confirmDanger()`；录音中/纪要未保存有 `beforeunload` 提醒。
- 静态资源版本参数在三份 HTML 中保持一致；更新 `app.js/app.css/todo-sort.js` 后必须 bump。

### 4.4 核心交互链路

1. **会议**：列表/工作台 → 详情 → `openMeetingModal()` 统一新建/编辑。
   - 新建不显示结束时间字段；创建成功后直达详情。
   - 详情页由 `nextAction(m, minutes)` 计算唯一主按钮，其余收进「更多操作」。
2. **手动纪要**：`openMinutesModal(mode)` 统一编辑器，摘要/议题/决策/待办四块；底部「仅保存草稿 / 取消 / 保存并发布」。
3. **摘要 AI 识别**：`POST /api/minutes/ai/extract?userId=`，结果只填表单，不落库。
4. **AI 生成纪要**：上传录音/文字稿后创建任务；全局任务 Dock 轮询；完成/失败保留结果卡。
5. **批量生成**：文件勾选/全选 → `batch-precheck` → `batch-parse` → Dock 总进度 + 逐文件状态 + 来源标签/冲突区。
6. **待办派发**：会议详情「待办确认」、工作台「我发起的待确认」、待办中心「我发起的」共用 `openDispatchModal()`；支持单条/批量/便签拖拽。
7. **待办执行**：`todoActions(t)` 按“当前用户 + 状态”只生成一个主按钮（接单/开始/完成/改派/确认派发），取消等收进「更多」。

## 5. 数据库模型

### 5.1 表清单（13 张）

| 表 | 作用 | 关键约束/索引 |
|---|---|---|
| `sys_dept` | 部门树 | `parent_id` 逻辑父级；`idx_parent` |
| `sys_user` | 员工 | `uk_account(account)`；`idx_dept`；密码 BCrypt；`status` 1/0 |
| `meeting` | 会议 | `start_time NOT NULL`、`end_time NULL`、`location`、`template_type`；`idx_organizer/status/start_time` |
| `meeting_file` | 会议文件 | `category AUDIO/TEXT`、`parse_status`、`tags`、`task_no`、`content`、`transcript_segments`、`content_source`；`idx_meeting/category/parse_status/task_no` |
| `meeting_participant` | 参会人 | `uk_meeting_user(meeting_id,user_id)` |
| `meeting_minutes` | 纪要版本 | `uk_meeting_version(meeting_id,version)`；`summary TEXT`、`topics/decisions LONGTEXT`（JSON 字符串）、`source_files`、`conflicts`、`batch_task_no` |
| `todo_item` | 待办 | `detail`、`confidence`、`source_quote`、`need_review`、`dispatch_status`、`dispatched_at`、`dispatcher_id`、`done_at`；`idx_assignee_status/idx_dispatch_status/idx_due_time/idx_meeting` |
| `notify_message` | 站内信 | `uk_user_type_biz(user_id,type,biz_id)`；`idx_user_read` |
| `ai_task` | AI 任务状态机 | `uk_task_no`；`idx_biz/idx_status`；批量字段 `batch_total/batch_succeeded/batch_failed/current_file` |
| `ai_batch_item` | 批量任务文件明细 | `uk_batch_file(batch_task_no,file_id)`；逐文件状态/进度/错误/`extract_json` |
| `ai_artifact` | AI 中间产物 | `task_id`、`stage`、`payload LONGTEXT`；`idx_task_stage` |
| `ai_call_log` | LLM 调用日志 | `prompt/response LONGTEXT`、token、延迟、成功标记 |
| `operation_log` | 操作审计 | `module/action/biz_id/detail`；`idx_module_biz` |

数据库**没有外键约束**；表之间是逻辑关联，清理数据必须按业务顺序处理。

### 5.2 关系图

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : "dept_id"
    sys_user ||--o{ meeting : "organizer_id"
    meeting ||--o{ meeting_participant : "meeting_id"
    sys_user ||--o{ meeting_participant : "user_id"
    meeting ||--o{ meeting_file : "meeting_id"
    meeting ||--o{ meeting_minutes : "meeting_id"
    meeting ||--o{ todo_item : "meeting_id"
    meeting_minutes ||--o{ todo_item : "minutes_id"
    sys_user ||--o{ todo_item : "assignee_id / creator_id / dispatcher_id"
    sys_user ||--o{ notify_message : "user_id"
    meeting ||--o{ ai_task : "biz_id（逻辑关联）"
    ai_task ||--o{ ai_batch_item : "batch_task_no"
    ai_task ||--o{ ai_artifact : "task_id"
    ai_task ||--o{ ai_call_log : "task_id"
```

### 5.3 字段级要点

- `meeting.start_time`：`NOT NULL`；新建必须提供。
- `meeting.end_time`：可空；只在 `changeStatus` 的 `FINISHED` 分支写入。
- `meeting.template_type`：`GENERAL/REVIEW/WEEKLY/ONE_ON_ONE/RETRO`，影响 AI Prompt 模板。
- `meeting.location`：`varchar(128)`；空字符串在 Service 中 `trimToNull` 后存 `NULL`。
- `meeting_minutes.summary`：`TEXT`；应用层统一限制 2000 字。
- `meeting_minutes.topics/decisions`：存 JSON 数组字符串，不是 MySQL `JSON` 类型；前端 `parseList()` 解析。
- `meeting_file.content`：该文件的转写/正文；`transcript_segments` 存 ASR 分句时间戳 JSON；`content_source` 为 `ASR/MANUAL`。
- `todo_item.content`：`varchar(500)`；AI 和手动都截/校验 500。
- `todo_item.source`：`AI` / `MANUAL`；`need_review`：AI 草稿为 1，手动默认 0。
- `todo_item.dispatch_status`：`DRAFT` / `DISPATCHED`；`dispatchInternal` 派发时把 `need_review` 清 0。
- `meeting_participant` 与 `meeting_minutes` 的唯一键决定不能重复插入同一参会人/同一版本。

## 6. API 清单

> 统一前缀 `/api`；除特别说明外，返回 `Result<T>`。
> 当前 18 个 MVC 注解类（15 个业务 RestController + 1 个页面 Controller + 2 个全局 Advice）、68 个方法级映射（不含类级 `@RequestMapping`、原生 Servlet、页面跳转）。
> 身份参数不是服务端认证，详见第 8 节。

### 6.1 认证与健康

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `POST` | `/api/auth/login` | `{account,password}` | BCrypt 登录；写 Session + `meeting_user_id` Cookie；返回 `UserVO` |
| `GET` | `/api/auth/session` | — | 从 Session 恢复当前用户；无会话返回 401 |
| `GET` | `/api/health` | — | 应用名、当前时间、`meeting_ai` 表数量 |

### 6.2 组织架构

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/dept/tree` | 内存拼部门树 |
| `POST` | `/api/dept` | 新建部门（ADMIN） |
| `PUT` | `/api/dept/{id}` | 编辑部门（ADMIN） |
| `DELETE` | `/api/dept/{id}` | 有子部门/员工时拒绝（ADMIN） |
| `GET` | `/api/user/page` | 分页，支持 `deptId`、`keyword` |
| `GET` | `/api/user/{id}` | 员工详情 |
| `POST` | `/api/user` | 新建员工（ADMIN） |
| `PUT` | `/api/user/{id}` | 编辑员工（ADMIN） |
| `DELETE` | `/api/user/{id}` | 删除员工（ADMIN） |

### 6.3 会议

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `GET` | `/api/meeting/page` | `page,size,status,keyword,deptId` | 会议分页，按开始时间倒序 |
| `GET` | `/api/meeting/{id}` | — | 详情（含参会人、录音/转写标记） |
| `POST` | `/api/meeting` | `MeetingForm`；query `organizerId` | 创建；`endTime` 强制 `NULL`，状态 `DRAFT` |
| `PUT` | `/api/meeting/{id}?userId=` | `MeetingForm` | 编辑；ADMIN/组织者；`PUBLISHED` 禁止；结束时间忽略 |
| `DELETE` | `/api/meeting/{id}?operatorId=` | — | 仅 `DRAFT` / `CANCELLED`；ADMIN/组织者 |
| `POST` | `/api/meeting/{id}/status?status=&operatorId=` | `status` | 状态机流转；ADMIN/组织者 |
| `POST` | `/api/meeting/{id}/upload?operatorId=` | multipart `file` | mp3/m4a/wav/aac/amr/txt；txt 直接写 `transcript` |
| `GET` | `/api/meeting/{id}/transcript` | — | 单独返回转写全文 |

### 6.4 会议文件

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/file/page?meetingId=&category=&tag=&keyword=` | 文件列表 |
| `POST` | `/api/file/upload?meetingId=&uploadedBy=` | 批量上传 `files[]`；txt ≤2MB |
| `PUT` | `/api/file/{id}?operatorId=` | 修改标签（≤5 个）与分类 |
| `DELETE` | `/api/file/{id}?operatorId=` | 删除记录与磁盘文件 |
| `POST` | `/api/file/batch-delete?operatorId=` | 批量删除 |
| `GET` | `/api/file/{id}/preview` | 录音在线播放；支持 `Range`（206） |
| `GET` | `/api/file/{id}/text` | 文字稿内容；AUDIO 返回该文件转写 |
| `POST` | `/api/file/{id}/parse?operatorId=` | 以该文件为输入创建 AI 任务 |
| `GET` | `/api/file/batch-precheck?meetingId=&fileIds=&operatorId=` | 批量预检：数量/大小/时长/预计耗时/不可用原因 |
| `POST` | `/api/file/batch-parse?meetingId=&operatorId=` | body `{"fileIds":[1,2]}`；创建批次 + 逐文件明细 |

权限：ADMIN、会议组织者或上传人。启动时 `MeetingFileSchemaInitializer` 幂等建表，失败只告警。

### 6.5 纪要

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `GET` | `/api/minutes/{id}` | — | 纪要详情 |
| `GET` | `/api/minutes/meeting/{meetingId}/latest` | — | 最新版本 |
| `GET` | `/api/minutes/meeting/{meetingId}/versions` | — | 所有版本倒序 |
| `POST` | `/api/minutes/ai/extract?userId=` | `{meetingId,summary}` | 只生成 `topics/decisions/todos`，不落库 |
| `POST` | `/api/minutes?userId=` | `MinutesForm` | 手动创建；可 `publishNow=true` |
| `PUT` | `/api/minutes/{id}?userId=` | `MinutesForm` | 编辑草稿；发布版拒绝 |
| `POST` | `/api/minutes/{id}/publish?userId=` | — | 发布；要求摘要非空；通知组织者+参会人 |
| `GET` | `/api/minutes/{id}/export?format=docx\|pdf` | — | 导出 Word/PDF；无身份校验（GET 不经拦截器）；`format` 非法返回 400 |

### 6.6 待办

| 方法 | 路径 | 参数/请求体 | 说明 |
|---|---|---|---|
| `GET` | `/api/todo/page` | `page,size,assigneeId,status,dispatchStatus,meetingId,creatorId,keyword,viewerId` | 传 `viewerId` 时普通员工只看本人相关；ADMIN/MANAGER 全量 |
| `GET` | `/api/todo/summary?userId=` | — | `draft/draftMine/pending/doing/done/overdue/total` |
| `GET` | `/api/todo/{id}` | — | 详情 |
| `POST` | `/api/todo?creatorId=` | `TodoForm` | `dispatchNow=true` 时插入后立即派发 |
| `PUT` | `/api/todo/{id}?operatorId=` | `TodoForm` | 更新；ADMIN/创建人/派发人 |
| `DELETE` | `/api/todo/{id}?operatorId=` | — | 只有 `PENDING/CANCELLED` 可删 |
| `POST` | `/api/todo/{id}/dispatch?operatorId=` | `{assigneeId,dueTime}` | 仅 `DRAFT`；创建人/ADMIN |
| `POST` | `/api/todo/{id}/reassign?operatorId=` | `{assigneeId,dueTime}` | 已派发可改派，重置 `PENDING` |
| `POST` | `/api/todo/dispatch-batch?operatorId=` | `[{id,assigneeId,dueTime}]` | 批量确认派发 |
| `POST` | `/api/todo/{id}/status?status=&operatorId=` | — | 接单/开始/完成/取消 |
| `POST` | `/api/todo/scan-overdue` | — | 手动触发逾期扫描 |

### 6.7 消息、审计、检索、统计

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/notify/list?userId=&readFlag=&limit=` | 当前用户站内信，倒序 |
| `GET` | `/api/notify/unread-count?userId=` | 未读数 |
| `POST` | `/api/notify/{id}/read?userId=` | 标记单条已读 |
| `POST` | `/api/notify/read-all?userId=` | 全部已读 |
| `GET` | `/api/audit/recent?limit=` | 最近操作日志，最多 200 条 |
| `GET` | `/api/search?keyword=&limit=` | 会议/纪要/待办/文件四类结果 |
| `GET` | `/api/statistics/meeting-status?startDate=&endDate=&status=` | 按状态/日期统计会议 |
| `GET` | `/api/statistics/meeting-status/form` | `@ModelAttribute` 绑定版本 |

### 6.8 AI 任务与引擎设置

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/ai/task?meetingId=&operatorId=` | 要求已有 `audioPath` 或 `transcript`；同会议不能有运行中任务；校验会议管理权限 |
| `GET` | `/api/ai/task/latest?meetingId=` | 最近一次任务，用于刷新后恢复 |
| `GET` | `/api/ai/task/running` | 所有执行中的任务（含会议标题） |
| `GET` | `/api/ai/task/{taskNo}` | 轮询状态/进度/错误/耗时 |
| `POST` | `/api/ai/task/{taskNo}/retry?operatorId=` | 只有 `FAILED` 可重试；批量任务重置文件明细 |
| `GET` | `/api/ai/status` | 当前 AI 开关、`provider`（`ollama`/`cloud`）、生效模型名、是否已配 Key、ASR provider/模型 |
| `GET` | `/api/ai/settings` | 本地 + 云端两套配置；`apiKey` 只返回 `apiKeyMasked` 与 `apiKeyConfigured`，不回显明文 |
| `PUT` | `/api/ai/settings?operatorId=` | 保存并即时生效（无需重启）；**仅 ADMIN**，否则 403；`clearApiKey=true` 可清空 Key |
| `POST` | `/api/ai/settings/test?operatorId=` | 用表单里未保存的配置真实调用一次模型，返回连通性、耗时、token 数与样例；**仅 ADMIN**；失败也返回 `code=0`，由前端显示红色提示 |

`ai_task.status`：`QUEUED → TRANSCRIBING → SEGMENTING → EXTRACTING → MERGING → NORMALIZING → SUCCESS`；批量任务额外支持 `PARTIAL_SUCCESS`；任一步异常 → `FAILED`。

`AiTaskScheduler` 每 5 分钟回收 `updated_at` 超过 30 分钟无进展的任务，置 `FAILED` 并同步 `meeting_file.parse_status`；批量任务只标记未成功的文件明细。

### 6.9 页面跳转与原生组件（课程演示）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/` | `redirect:/index.html` |
| `GET` | `/entry` | `forward:/index.html` |
| `GET` | `/legacy/meeting/{id}` | `redirect:/app.html#meeting/{id}` |
| `GET` | `/legacy/ping` | 原生 `@WebServlet`，返回固定 JSON + sessionId |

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
- `ONGOING` 分支在“当前时间早于 startTime”时把 `startTime` 改为当前时间。
- `FINISHED` 分支若已有 `DRAFT` 纪要，直接置为 `MINUTES_PENDING`。
- `meeting_minutes` 发布时 `markPublished` 会把会议直接置为 `PUBLISHED`。
- `MeetingService.applyTranscript` 只写转写文本，不推进会议状态。
- `markMinutesPending` 只允许 `FINISHED → MINUTES_PENDING`。
- `MinutesService.publish` 会校验会议状态：`CANCELLED`、`DRAFT`、`ONGOING` 均拒绝发布。

### 7.2 纪要版本与手动待办

- 每次新建都是新 `version`，由 `nextVersion()` 取同会议最大版本 +1。
- `createManual`：校验权限 → 校验摘要（必填、≤2000）→ 清洗 `topics/decisions` JSON → 插入纪要 → `syncManualTodos`。
- `syncManualTodos`：先删除同一 `minutesId` 下 `source=MANUAL&dispatch_status=DRAFT` 的旧草稿，再逐条 `TodoService.create`；已派发/已完成不动。
- 首次手动纪要只在会议 `FINISHED` 时推进到 `MINUTES_PENDING`；已有正式版本时，新草稿不把会议打回。
- `publish`：检查摘要非空、权限 → 置 `confirm_status=PUBLISHED`、`published_by/published_at` → `markPublished` → 给组织者和参会人发 `MINUTES_PUBLISHED` 站内信（幂等）。
- 已发布版本的 `PUT` 返回错误；前端只能“新建纪要版本”。

### 7.3 AI 流水线（单文件与批量）

```mermaid
sequenceDiagram
    participant U as 用户
    participant API as AiTaskController / FileController
    participant R as AiTaskRunner
    participant ASR as TranscribeService
    participant P as MinutesPipeline
    participant LLM as LlmClient
    participant DB as MySQL

    U->>API: POST /api/ai/task 或 /api/file/{id}/parse
    API->>DB: ai_task QUEUED
    R->>DB: TRANSCRIBING 10%
    alt 已有 transcript
        R->>R: 直接复用
    else 有音频
        R->>ASR: ffmpeg → 16k wav → whisper
        ASR-->>R: transcript + segments
    end
    R->>R: TranscriptCorrector 术语纠错
    R->>DB: SEGMENTING 20%
    R->>P: TextChunker 切块（1200/100）
    loop 每块
        R->>P: extract()
        P->>LLM: /api/chat 或 /chat/completions
        LLM-->>P: AiMinutesJson
        P->>DB: ai_call_log / ai_artifact
    end
    R->>P: merge()（失败本地合并）
    R->>P: normalize()
    P->>P: 人名白名单 + quote 校验 + 日期换算 + 去重 + 置信度
    P->>DB: saveAiDraft / createAiTodos
    R->>DB: SUCCESS 100%
```

批量路径：

- `FileService.batchPrecheck` 校验 ≤10 文件、≤1GB、音频≤3h，返回预计耗时与不可用原因。
- `FileService.batchParse` 创建 `ai_task`（`batch_total`）+ `ai_batch_item` 明细；事务提交后异步执行。
- `AiTaskRunner.runBatch/processBatchItem` 逐文件“转写/读取 → 切块 → 抽取 → 文件级归并”，写 `ai_batch_item.extract_json` 与文件状态。
- 全部文件完成后 `MinutesPipeline.mergeFiles` 跨文件归并，再归一化、落一份 `meeting_minutes` 草稿；支持 `PARTIAL_SUCCESS`、来源标签、冲突待确认。

规则兜底：

- `TranscriptCorrector`：内置会议高频同音错字词表。
- `DateResolver`：模型只输出 `dueText`；代码以会议 `startTime` 为基准换算，默认 18:00。
- `AssigneeResolver`：负责人必须在参会人+组织者白名单；quote 含姓名直接采信；quote 不含但全文出现则采信并标记复核；全文没有则置空；模型没给姓名时用 25 字上下文 + “姓名+标点”兜底。
- `MinutesPipeline`：议题按标题去重、决策按去标点内容去重、摘要截 2000 字、待办内容去重并计算置信度（0.3–0.95）。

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
- `dispatch-batch` 对每条逐项校验，中途失败由事务回滚。

### 7.6 通知、审计、定时、监控

- `NotifyService.send` 幂等键：`user_id + type + biz_id`；相同业务对象的同类消息只发一次。
- `AuditService.record` 写 `operation_log`；主要动作：会议/纪要/待办创建、派发、改派、状态变更、发布。
- `TodoScheduler` 每天 09:00 调 `scanOverdue`；演示也可手动 `POST /api/todo/scan-overdue`。
- `AiTaskScheduler` 每 5 分钟回收超时任务。
- AI 专用线程池 `aiExecutor`：核心 2、最大 4、队列 20、`CallerRunsPolicy`。
- `ServiceTimingAspect` 统计 Service 耗时，≥200ms 记 WARN；不改业务数据。
- `RequestTraceFilter` 为每个请求生成 `X-Trace-Id` 并写入 MDC。

## 8. 权限与身份现状（重要）

| 场景 | 代码行为 | 风险/说明 |
|---|---|---|
| 登录 | `AuthService` 校验账号 + BCrypt；`AuthController` 写 Session（8h）与 HttpOnly Cookie | 前端仍以 `localStorage.meetingUser` 为主；换浏览器/清缓存会丢登录态 |
| 请求身份 | Session 优先；否则 `operatorId/userId/creatorId/uploadedBy/organizerId` 参数或 `X-Operator-Id` 头 | 可伪造；不是服务端认证 |
| 写请求闸门 | `LoginInterceptor` 校验身份存在且 `status != 0` | 只拦写请求；不校验角色；`/api/auth/login`、`/api/auth/session`、`/api/health` 放行 |
| 会议编辑 | `MeetingService.update` 校验 ADMIN/组织者 | 较完整的服务端校验 |
| 会议删除/状态 | `MeetingController.delete/changeStatus` 要求 `operatorId`；ADMIN/组织者 | 缺参数 400，越权 403 |
| 纪要 | `MinutesService.checkManagePermission`：ADMIN/组织者/纪要创建人 | 手动创建时权限校验传 `createdBy=null`，但落库 `created_by=当前用户`；创建人可后续编辑/发布 |
| 待办派发 | `checkConfirmPermission`：ADMIN 或 `creatorId` 本人 | 代码 403 文案仍写“会议组织者或管理员”，实际按创建人判断；组织者不是创建人时同样 403 |
| AI 纪要草稿 | `MinutesService.saveAiDraft` 固定 `created_by=1L` | 管理员成为草稿创建人；非管理员组织者的所有者语义不准，编辑权限仍按组织者/ADMIN 放行 |
| 待办改派/取消 | `checkManagePermission`：ADMIN/创建人/派发人；取消还允许负责人本人 | 普通 MANAGER 不是创建人/派发人则 403 |
| 待办接单/开始/完成 | 仅 `assigneeId` 本人 | 不允许经理替员工执行 |
| 待办更新/删除 | `TodoController.update/delete` 要求 `operatorId`；ADMIN/创建人/派发人 | 已补参数校验 |
| 用户/部门 | `UserService`/`DeptService` 写操作 `checkAdmin` | 读接口无角色限制 |
| 会议文件 | `FileService.checkPermission`：ADMIN/组织者/上传人 | 上传/改标签/删除/解析一致 |
| AI 任务 | `AiTaskService.create/retry` 调 `MeetingService.assertCanManage` | 需 ADMIN/组织者 |
| 全局搜索 | `/api/search` 无身份/范围过滤 | 任意访问者（GET 不经过登录拦截）可搜全库会议/纪要/待办/文件 |
| 会议统计 | `/api/statistics/**` 无身份校验 | 只读统计，风险较低 |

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

### 9.2 部署视图

```mermaid
flowchart LR
    Browser[浏览器] -->|HTTP :8080| Boot[Spring Boot jar]
    Boot --> MySQL[(MySQL 8.4 :3306 / meeting_ai)]
    Boot -->|HTTP :11434| Ollama[Ollama qwen3.5:9b]
    Boot -.->|可选 HTTPS| Cloud[OpenAI 兼容云端 LLM]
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

## 10. “改哪里”速查

| 需求 | 首选修改位置 | 连带检查 |
|---|---|---|
| 会议字段/状态/结束时间/模板 | `meeting/service/MeetingService.java`、`MeetingForm.java`、`app.js openMeetingModal/renderDetail` | `db/schema.sql`、`MeetingController`、`FACTS.md` |
| 纪要结构/发布规则 | `minutes/service/MinutesService.java`、`MinutesForm.java`、`app.js openMinutesModal` | 会议状态、待办同步、通知、版本唯一键 |
| 摘要 AI 识别 | `minutes/service/MinutesSummaryAiService.java`、`PromptTemplates.summaryExtractSystem` | `MinutesController.extract`、权限、2000 字限制、前端 `aiExtract` |
| 待办派发/权限 | `todo/service/TodoService.java`、`TodoController.java`、`app.js todoActions` | `todo_item` 字段、站内信、审计、页签查询 |
| 会议文件/预览/批量 | `file/service/FileService.java`、`FileController.java`、`app.js renderFilesCard` | `meeting_file`、`ai_batch_item`、Dock |
| AI 流水线 | `ai/service/AiTaskRunner.java`、`ai/pipeline/*`、`PromptTemplates` | `ai_task` 状态、`ai_artifact`、纪要/待办落库 |
| 全局搜索 | `search/SearchService.java`、`app.js openSearchPalette` | 权限范围、SQL 注入/通配符转义 |
| 会议统计 | `statistics/controller/StatisticsController.java`、`statistics/mapper/StatisticsMapper.java` | 日期绑定、枚举转换 |
| 登录/Session/拦截器 | `auth/AuthController.java`、`common/web/LoginInterceptor.java`、`WebConfig.java` | 前端登录态、写请求参数 |
| 前端整体布局 | `static/app.js`、`static/app.css`、`static/app.html`、`todo-sort.js` | 静态版本参数、`node --check`、浏览器缓存 |
| 数据库 | `db/schema.sql` + 新 migration 脚本 | 现有数据迁移、`demo_dataset.sql`、实体字段、`FACTS.md` |

## 11. 架构已知限制

- 无数据库外键；删除顺序、孤儿数据靠应用逻辑和脚本维护。
- 登录虽已写 Session/Cookie，但前端仍以 localStorage 为主；身份参数可伪造。
- 会议/待办/用户/部门的部分读接口、搜索、统计缺少数据范围隔离。
- AI 流水线只支持“转写文本 → 摘要/议题/决策/待办”，无说话人分离、无 RAG/向量检索、无缓存。
- 前端全部逻辑集中在约 4569 行 `app.js`，无模块化；大改时容易引入全局状态耦合。
- `meeting_minutes.topics/decisions` 用字符串存 JSON，查询/统计能力弱。
- 集成测试依赖真实 MySQL，CI 化前需准备数据库环境。
- 全局搜索用 SQL `LIKE`，无全文索引；数据量大时性能会下降。
