# 系统架构

> 本文件与当前仓库代码核对同步。核心口径：141 个主源码 Java 文件、35 个测试类（249 项单元测试 + 13 项集成测试）、39 个前端 TS/TSX 文件、13 张 MySQL 表、19 个 MVC/Advice 类、72 个方法级接口映射。

## 1. 分层架构

```mermaid
flowchart TB
    subgraph FE["前端 · React 19 + TypeScript + Vite 8 + Tailwind CSS 4"]
        L["登录页 LoginPage"]
        W["工作台：首页 / 会议 / 日历 / 待办 / 组织 / 消息"]
        S["全局命令面板 CommandPalette"]
        D["后台任务 Dock & 网页录音条"]
    end

    subgraph WEB["接入层 · Spring MVC + Web 组件"]
        C1["MeetingController / FileController"]
        C2["MinutesController / TodoController"]
        C3["NotifyController / AiTaskController / AiSettingsController"]
        C4["DeptController / UserController / AuthController"]
        C5["SearchController / StatisticsController / HealthController"]
    end

    subgraph BIZ["业务层 · Spring Boot 3.3.5 + MyBatis-Plus 3.5.7"]
        S1["MeetingService / FileService"]
        S2["MinutesService / TodoService"]
        S3["NotifyService / AuditService"]
        S4["DeptService / UserService / SearchService"]
    end

    subgraph AI["AI 编排层 · 只产草稿"]
        P["MinutesPipeline"]
        R["AiTaskRunner 状态机"]
        ASR["WhisperTranscribeService / CloudTranscribeService / TencentFlashAsrClient"]
        TC["TranscriptCorrector"]
        LLM["OllamaLlmClient / OpenAiCompatLlmClient"]
        DR["DateResolver"]
        AR["AssigneeResolver"]
    end

    subgraph DATA["数据与模型层"]
        DB[("MySQL 8.4 (13 张表)")]
        FS[("backend/uploads/")]
        OLL[("Ollama qwen3.5:9b / 云端 OpenAI 兼容")]
        WH[("mlx-whisper / faster-whisper / 腾讯云闪速 ASR")]
    end

    FE --> WEB
    WEB --> BIZ
    WEB --> R
    R --> ASR --> WH
    ASR --> TC
    TC --> P
    R --> P --> LLM --> OLL
    P --> DR
    P --> AR
    BIZ --> DB
    R --> DB
    ASR --> FS
    P --> DB
```

**边界原则**：AI 编排层只能写 `ai_task`、`ai_batch_item`、`ai_artifact`、`ai_call_log`；纪要与待办由业务层落库。AI 待办一律落 `dispatch_status=DRAFT`，必须由创建人/管理员人工确认，才写 `DISPATCHED`、发站内信、进入员工执行队列。

## 2. AI 流水线（单文件与批量）

```mermaid
sequenceDiagram
    participant U as 用户
    participant API as AiTaskController / FileController
    participant R as AiTaskRunner
    participant ASR as ASR 引擎
    participant P as MinutesPipeline
    participant LLM as LLM 引擎
    participant DB as MySQL

    U->>API: POST /api/ai/task 或 /api/file/{id}/parse
    API->>DB: ai_task = QUEUED
    API-->>U: taskNo
    R->>DB: TRANSCRIBING
    R->>ASR: ffmpeg 转 16k wav → mlx-whisper / faster-whisper / 云端 ASR
    ASR-->>R: transcript + segments
    R->>R: TranscriptCorrector 术语纠错
    R->>DB: SEGMENTING
    R->>P: 切块（默认 chunk-size=4500 / chunk-overlap=200）
    loop 每个文本块
        R->>LLM: 抽取 JSON（议题/决策/待办）
        LLM-->>R: JSON
        R->>DB: ai_artifact / ai_call_log
    end
    R->>DB: MERGING
    R->>LLM: 归并多块 JSON（失败则本地合并）
    R->>DB: NORMALIZING
    R->>P: 人名对齐 + 日期换算 + 去重 + 置信度
    P->>DB: 纪要草稿 + 待办草稿(dispatch_status=DRAFT)
    R->>DB: SUCCESS
```

- 默认切块参数定义在 `backend/src/main/resources/application.yml`：`ai.llm.chunk-size=4500`、`ai.llm.chunk-overlap=200`，支持环境变量 `AI_LLM_CHUNK_SIZE`、`AI_LLM_CHUNK_OVERLAP` 覆盖。
- 批量路径支持多文件预处理、逐文件解析、跨文件归并，以及 `PARTIAL_SUCCESS` 部分成功状态。
- 前端通过 `vite.config.ts` 打包输出到 `backend/src/main/resources/static/`，使后端单 Jar 即可离线运行。

## 3. `ai_task` 状态机

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> TRANSCRIBING
    TRANSCRIBING --> SEGMENTING
    SEGMENTING --> EXTRACTING
    EXTRACTING --> MERGING
    MERGING --> NORMALIZING
    NORMALIZING --> SUCCESS
    NORMALIZING --> PARTIAL_SUCCESS: 批量部分失败
    TRANSCRIBING --> FAILED
    EXTRACTING --> FAILED
    MERGING --> FAILED
    NORMALIZING --> FAILED
    FAILED --> QUEUED: 重试
    SUCCESS --> [*]
    PARTIAL_SUCCESS --> [*]
```

## 4. 会议状态机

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

## 5. 待办状态机

待办拆成「派发状态」和「执行状态」两条线（详述见 [todo-workflow.md](todo-workflow.md)）：

```mermaid
stateDiagram-v2
    [*] --> DRAFT: AI 生成 / 手工存草稿
    DRAFT --> DISPATCHED: 创建人/管理员确认派发
    DRAFT --> CANCELLED: 忽略草稿
    DISPATCHED --> DISPATCHED: 改派（重置执行状态）
```

```mermaid
stateDiagram-v2
    [*] --> PENDING: 派发时重置
    PENDING --> ACCEPTED: 负责人接单
    ACCEPTED --> DOING: 负责人开始
    DOING --> DONE: 负责人完成
    PENDING --> OVERDUE: 定时扫描
    ACCEPTED --> OVERDUE: 定时扫描
    DOING --> OVERDUE: 定时扫描
    OVERDUE --> DOING: 负责人开始
    OVERDUE --> DONE: 负责人完成
    PENDING --> CANCELLED
    ACCEPTED --> CANCELLED
    DOING --> CANCELLED
    DONE --> [*]
    CANCELLED --> [*]
```

**权限边界**：`ACCEPTED` / `DOING` / `DONE` 只有 `assignee_id` 本人能操作；改派/取消限 ADMIN、创建人、派发人，取消还允许负责人本人；`scanOverdue` 只扫 `DISPATCHED`，草稿不会自动逾期。

## 6. 数据模型（13 张表）

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : has
    sys_user ||--o{ meeting : organizes
    meeting ||--o{ meeting_participant : has
    sys_user ||--o{ meeting_participant : attends
    meeting ||--o{ meeting_file : has
    meeting ||--o{ meeting_minutes : has
    meeting ||--o{ todo_item : produces
    meeting_minutes ||--o{ todo_item : generates
    sys_user ||--o{ todo_item : assigned
    sys_user ||--o{ notify_message : receives
    meeting ||--o{ ai_task : triggers
    ai_task ||--o{ ai_batch_item : contains
    ai_task ||--o{ ai_artifact : produces
    ai_task ||--o{ ai_call_log : logs
```

核心表清单（见 `db/schema.sql`）：`sys_dept`、`sys_user`、`meeting`、`meeting_file`、`meeting_participant`、`meeting_minutes`、`todo_item`、`notify_message`、`ai_task`、`ai_batch_item`、`ai_artifact`、`ai_call_log`、`operation_log`。

## 7. 运行与部署视图

```mermaid
flowchart LR
    Browser["浏览器"] -->|"HTTP :8080"| Boot["Spring Boot 3.3.5 (内嵌 React 静态资源)"]
    Boot --> MySQL[("MySQL 8.4 :3306")]
    Boot -->|"HTTP :11434 (可选云端 HTTPS)"| Ollama["Ollama qwen3.5:9b"]
    Boot -->|"ProcessBuilder"| Py["Python + mlx-whisper / faster-whisper"]
    Py --> Model[("本地 Whisper 模型 (自行下载)")]
    Boot --> Uploads[("backend/uploads/")]
```

默认完全可在本地运行（模型与第三方组件需用户自行安装下载）；若启用云端大模型或腾讯云闪速 ASR，可通过 `.env` 环境变量或前端 AI 设置弹窗切换。
