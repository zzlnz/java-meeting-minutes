<div align="center">

# 会议智记（Meeting AI）

**基于 Spring Boot + React + 本地/云端双模 AI 的智能会议纪要与待办生成系统**

[简体中文](README.md) · [English](README.en.md)

[![CI](https://github.com/zzlnz/java-meeting-minutes/actions/workflows/ci.yml/badge.svg)](https://github.com/zzlnz/java-meeting-minutes/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java 17](https://img.shields.io/badge/Java-17-orange.svg)](https://openjdk.org/projects/jdk/17/)
[![React 19](https://img.shields.io/badge/React-19-61DAFB.svg)](https://react.dev/)

</div>

---

## 项目定位

一句话概括：**先把传统会议与待办业务跑通，再用 AI 把“听录音、写纪要、抽待办”自动化。**

- **业务独立可用**：关闭 AI 开关（`ai.enabled=false`）后，仍可完整走通「建部门 → 建会议 → 手写纪要 → 建待办 → 派发 → 收站内信 → 接单/完成」。
- **AI 只产草稿，人工把关**：语音转写、摘要/议题/决策抽取、待办候选提取全部只生成草稿（`dispatch_status=DRAFT`），经创建人或管理员确认后才正式发布与派发通知。
- **本地优先，按需切云端**：默认使用本机 Whisper（macOS Apple Silicon `mlx-whisper` 或跨平台 `faster-whisper`）+ Ollama `qwen3.5:9b`，也可在环境变量或前端 AI 设置中切换至 OpenAI 兼容云端大模型与腾讯云闪速 ASR。

---

## 核心功能

| 模块 | 已实现能力 |
|---|---|
| **组织架构** | 三层部门树、员工 CRUD、按部门筛选、角色与停用状态管理 |
| **会议管理** | 会议 CRUD、六状态流转、参会人管理、多模板支持、录音/文字稿上传 |
| **文件与录音** | 多文件上传（含查重）、分类标签、在线播放（支持 Range）、文字稿预览、浏览器端录音 |
| **会议纪要** | 结构化手动编辑、AI 草稿生成、历史版本管理、摘要辅助识别、Word (`.docx`) / PDF 导出 |
| **待办工作流** | `dispatch_status × status` 双维度状态机、草稿确认/批量派发、改派、逾期定时扫描、列表/看板双视图 |
| **AI 任务中心** | 状态机（含 `PARTIAL_SUCCESS`）、失败重试、中间产物与调用日志记录、多文件批量归并 |
| **站内信与检索** | 派发/改派/逾期/发布通知、未读计数、全局命令面板检索（会议/纪要/待办/文件）、操作审计日志 |

详见 [docs/architecture.md](docs/architecture.md) 与 [docs/todo-workflow.md](docs/todo-workflow.md)。

---

## 架构与技术栈

```mermaid
flowchart TB
    subgraph FE["前端 · React 19 + TypeScript + Vite 8"]
        UI["工作台（会议 / 纪要 / 待办 / 日历 / 组织 / 消息）"]
        TOOLS["网页录音条 · 后台任务 Dock · 全局检索"]
    end

    subgraph APP["后端应用 · Spring Boot 3.3.5 + MyBatis-Plus 3.5.7（单 Jar 部署）"]
        API["REST API 接入层（19 个 Web 组件 · Session 鉴权）"]

        subgraph BIZ["核心业务层（关闭 AI 仍可独立运行）"]
            CORE["会议 / 文件 / 组织 / 站内信 / 审计 / 检索"]
            GATE["人工确认闸门：纪要发布 · 待办派发 · DOCX / PDF 导出"]
        end

        subgraph AI["AI 编排层（仅产草稿，不直接发布）"]
            RUNNER["AiTaskRunner 任务状态机（单文件 / 批量归并）"]
            PIPE["MinutesPipeline（转写纠错 · 摘要抽取 · 日期 / 责任人解析）"]
        end
    end

    subgraph MODELS["本地优先 / 云端可选模型引擎"]
        ASR["ASR：mlx-whisper（macOS）/ faster-whisper（CPU）/ 腾讯云闪速 ASR"]
        LLM["LLM：Ollama qwen3.5:9b（本地）/ OpenAI 兼容云端接口"]
    end

    subgraph DATA["持久化与文件存储"]
        DB[("MySQL 8.4（13 张核心表）")]
        FS[("本地录音与附件 backend/uploads/")]
    end

    FE -->|"HTTP / JSON & Range 音频流"| API
    API --> CORE
    API --> GATE
    API -->|"提交异步 AI 任务"| RUNNER

    RUNNER -->|"音频转写"| ASR
    RUNNER --> PIPE
    PIPE -->|"结构化抽取"| LLM
    PIPE -.->|"写入 DRAFT 草稿"| GATE

    CORE --> DB
    GATE --> DB
    RUNNER --> DB
    CORE --> FS
    RUNNER -->|"读取音频"| FS
```

> 更细粒度的分层类图、AI 流水线时序图、状态机与数据模型 ER 图见 [docs/architecture.md](docs/architecture.md)。

| 层 | 选型 |
|---|---|
| **后端** | Java 17、Spring Boot 3.3.5、MyBatis-Plus 3.5.7、MySQL 8.4（Maven 单模块，141 个主源码 Java 文件） |
| **前端** | React 19、TypeScript 5.9、Vite 8、Tailwind CSS 4、TanStack Query 5、Zustand 5、Radix UI（39 个 TS/TSX 文件） |
| **语音转写 (ASR)** | macOS：`mlx-whisper`（`whisper-large-v3-turbo`）；跨平台：`faster-whisper`；可选腾讯云闪速 ASR |
| **大模型 (LLM)** | 默认 Ollama `qwen3.5:9b`；可选任意 OpenAI 兼容云端接口（运行时可在前端切换） |
| **文档导出** | Apache POI 6.0.0（`.docx`）、Apache PDFBox 3.0.8（`.pdf`） |
| **安全与会话** | BCrypt 密码散列 + `HttpSession` + `HttpOnly` Cookie（仅限本地/内网演示） |
| **测试** | JUnit 5 + Mockito + `@SpringBootTest`（35 个测试类：249 项单元测试 + 13 项集成测试） |

> 前端构建产物通过 [frontend/vite.config.ts](frontend/vite.config.ts) 直接输出到 `backend/src/main/resources/static/`，因此打包后的单个 Spring Boot Jar 即可独立提供前后端服务。

---

## 目录结构

```text
.
├── backend/                          # Spring Boot 3.3.5 + Maven 后端
│   ├── pom.xml
│   ├── application-local.yml.example # 本地数据库配置示例
│   ├── asr/                          # Python 语音转写桥接脚本
│   │   ├── transcribe.py             # macOS Apple Silicon (mlx-whisper)
│   │   └── transcribe_faster.py      # 跨平台 CPU (faster-whisper)
│   └── src/
│       ├── main/java/com/zhanshuihua/meeting/
│       ├── main/resources/           # application.yml, mapper, static 产物
│       └── test/java/                # 单元测试与 MySQL 集成测试
├── frontend/                         # React 19 + TypeScript + Vite 8 前端
│   ├── src/
│   │   ├── pages/                    # 首页 / 会议 / 详情 / 日历 / 待办 / 组织 / 消息 / 登录
│   │   ├── components/               # 布局、全局录音条、任务 Dock、弹窗与 UI 组件
│   │   ├── stores/                   # Zustand 状态管理
│   │   ├── lib/                      # API 请求、QueryClient 与工具函数
│   │   └── types/                    # TypeScript 接口类型
│   ├── package.json
│   └── vite.config.ts
├── db/                               # MySQL 建表、种子、演示数据与迁移脚本
│   ├── schema.sql                    # 13 张核心表
│   ├── seed.sql                      # 基础部门与演示账号
│   ├── demo_dataset.sql              # 可选完整演示数据
│   ├── reset_demo.sql                # 重置演示数据
│   ├── create_user.example.sql       # 创建本地 DB 账号示例
│   └── migration_*.sql               # 历史表结构增量迁移
├── docs/                             # 与当前源码同步的核心技术文档
│   ├── README.md
│   ├── architecture.md               # 系统架构、流水线与状态机
│   └── todo-workflow.md              # 待办派发双维度工作流
├── scripts/benchmark/                # AI 全流程基准评测脚本（纯标准库）
├── test-audio/                       # 纯文本示例会议笔记与多语种评测黄金标准
│   ├── README.md
│   ├── 会议笔记1.md
│   └── 会议笔记2.md
├── .github/                          # CI、Gitleaks、Dependabot 与 Issue/PR 模板
├── .env.example                      # 环境变量模板（含中英注释与占位符）
├── start.sh / start.command          # macOS / Linux 一键启动脚本
├── start.bat / start.ps1             # Windows 一键启动脚本
├── LICENSE                           # MIT License（仅覆盖本项目原创代码）
├── SECURITY.md                       # 安全策略与适用边界说明
├── CONTRIBUTING.md                   # 贡献指南
└── CHANGELOG.md                      # 版本变更记录
```

---

## 环境要求

- **基础运行环境（必需）**：
  - JDK 17+ 与 Maven 3.8+
  - MySQL 8.0 / 8.4
  - Node.js 20+（推荐 22）与 npm（仅修改或重新构建前端时需要）
- **本地 AI 运行环境（可选，推荐 macOS Apple Silicon）**：
  - `ffmpeg`（用于将音频转为 16kHz 单声道 WAV）
  - Python 3.10+ 独立虚拟环境：
    - macOS Apple Silicon（M1/M2/M3/M4）：安装 `mlx-whisper`，配合 `backend/asr/transcribe.py` 与 `mlx-community/whisper-large-v3-turbo`
    - Windows / Linux CPU：安装 `faster-whisper`，配合 `backend/asr/transcribe_faster.py` 与 `deepdml/faster-whisper-large-v3-turbo-ct2`
  - [Ollama](https://ollama.com/) 及本地模型（默认 `qwen3.5:9b`：`ollama pull qwen3.5:9b`）
- **云端替代方案（可选）**：无本地 GPU/统一内存时，可在 `.env` 中配置 OpenAI 兼容 LLM（`AI_LLM_PROVIDER=cloud`）或腾讯云闪速 ASR，或直接将 `AI_ASR_PROVIDER=mock` / `ai.enabled=false` 用于纯业务体验。

---

## 快速开始

### 1. 克隆仓库并准备本地配置

```bash
git clone https://github.com/zzlnz/java-meeting-minutes.git
cd java-meeting-minutes

# 复制环境变量模板（按需填入本机 Python/ffmpeg 路径或云端 Key）
cp .env.example .env

# 复制数据库密码配置模板并填写真实本地密码
cp backend/application-local.yml.example backend/application-local.yml
```

> 切勿提交 `.env`、`backend/application-local.yml` 或 `db/create_user.local.sql`。

### 2. 初始化 MySQL 数据库

```bash
# 1) 创建本地数据库与账号（请先把 <LOCAL_DB_PASSWORD> 换成你的密码）
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS meeting_ai DEFAULT CHARACTER SET utf8mb4;"
cp db/create_user.example.sql db/create_user.local.sql
# 编辑 db/create_user.local.sql 后执行：
mysql -uroot -p < db/create_user.local.sql

# 2) 导入表结构与基础种子数据
mysql -umeeting -p meeting_ai < db/schema.sql
mysql -umeeting -p meeting_ai < db/seed.sql
# （可选）导入完整演示数据集：
# mysql -umeeting -p meeting_ai < db/demo_dataset.sql
```

### 3. 一键启动

- **macOS / Linux**：
  ```bash
  ./start.sh          # 启动（也支持 restart / stop / status / logs）
  # 或在 Finder 中双击 start.command
  ```
- **Windows**：
  ```bat
  start.bat           # 或 start.bat status / stop / restart / logs
  ```

启动成功后访问 `http://localhost:8080`，健康检查接口为 `http://localhost:8080/api/health`。

---

## 构建与测试

```bash
# 后端单元测试（不依赖 MySQL、不下载模型权重）
cd backend && mvn -B test -Dtest='!*IntegrationTest,!*ServerTest'

# 后端打包（跳过测试）
cd backend && mvn -B -DskipTests package

# 前端类型检查与构建（输出至 backend/src/main/resources/static/）
cd frontend && npm ci && npm run typecheck && npm run build

# 前端开发模式（代理 /api 到 localhost:8080）
cd frontend && npm run dev

# 后端全量测试（需本地已配置 meeting_ai MySQL 数据库）
cd backend && mvn -B test
```

> `PdfMinutesWriterTest` 会根据运行机是否安装中文字体自动跳过对应分支（本机存在中文字体时跳过“无字体降级”测试，无中文字体时跳过渲染测试）。

---

## 第三方组件致谢与许可边界

本仓库的 **MIT License 仅覆盖本项目原创源码与文档**，不包含也不重新分发任何第三方源码、模型权重或测试音视频文件。以下外部依赖/模型需由用户自行安装下载，并遵循各自原有许可协议：

- **[mlx-whisper](https://github.com/ml-explore/mlx-examples)**（Apple Silicon 语音识别）— 请参阅其官方仓库许可条款。
- **[faster-whisper](https://github.com/SYSTRAN/faster-whisper)**（跨平台 CTranslate2 语音识别）— 请参阅其官方仓库许可条款。
- **Whisper 模型权重**（如 `mlx-community/whisper-large-v3-turbo`）— 遵循 OpenAI Whisper 及对应权重发布页许可。
- **[Ollama](https://ollama.com/)** 与 **Qwen 模型权重**（如 `qwen3.5:9b`）— 请参阅 Ollama 与通义千问官方模型许可协议。
- **[FFmpeg](https://ffmpeg.org/)** — 音视频转码工具，请遵守其发行版对应许可（LGPL/GPL）。
- Java 与前端第三方依赖（Spring Boot、MyBatis-Plus、Apache POI、Apache PDFBox、React 等）均通过 Maven / npm 在构建时拉取，遵循各自的开源许可。

---

## 隐私与安全提示

- **本地处理优先**：在默认 Ollama + 本地 Whisper 模式下，录音转写与纪要抽取全程在本机完成，无需上传会议内容到第三方云服务。
- **严禁提交敏感数据**：请勿将真实会议录音、转写原文、参会人真实联系方式、API Key、数据库密码或本地数据库文件提交到 Git。
- **适用边界警告**：本项目包含面向本地演示的简化鉴权设计（如无 Session 时支持 `operatorId` 参数及种子账号默认演示口令 `123456`），**切勿直接部署到公网生产环境**。详情请阅读 [SECURITY.md](SECURITY.md)。

---

## 已知限制与后续计划

- 当前未接入说话人分离（diarization 仅在部分云端 ASR 引擎中可选）。
- 待办改派/取消暂未按部门层级做数据范围隔离，后续可引入完整 RBAC / Spring Security 与 JWT 鉴权。
- 公开仓库不含大型音频样本文件；如需本地跑多语种基准评测，可自行准备音频并对照 [test-audio/README.md](test-audio/README.md) 与 [scripts/benchmark/run_benchmark.py](scripts/benchmark/run_benchmark.py) 运行。

---

## License

本项目原创代码基于 [MIT License](LICENSE) 开源（Copyright © 2026 zzlnz）。第三方插件、库与模型权重遵循其各自原有许可协议。
