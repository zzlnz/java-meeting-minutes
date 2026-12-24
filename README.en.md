<div align="center">

# Meeting AI (会议智记)

**AI-assisted meeting minutes & action-item workspace built with Spring Boot, React, and switchable local/cloud AI models**

[English](README.en.md) · [简体中文](README.md)

[![CI](https://github.com/zzlnz/java-meeting-minutes/actions/workflows/ci.yml/badge.svg)](https://github.com/zzlnz/java-meeting-minutes/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java 17](https://img.shields.io/badge/Java-17-orange.svg)](https://openjdk.org/projects/jdk/17/)
[![React 19](https://img.shields.io/badge/React-19-61DAFB.svg)](https://react.dev/)

</div>

---

## Overview

**Meeting AI** runs a full meeting & action-item workflow first, then layers AI automation on top for transcription, minutes drafting, and structured todo extraction.

- **Works without AI**: When `ai.enabled=false`, users can still manage departments, meetings, manual minutes, todos, notifications, and task execution end to end.
- **Human-in-the-loop gate**: AI outputs are strictly drafts (`dispatch_status=DRAFT`). Nothing is published or dispatched to assignees until explicitly reviewed and confirmed by the creator or an admin.
- **Local-first, cloud-optional**: Defaults to local Whisper (`mlx-whisper` on Apple Silicon or `faster-whisper` on CPU) + Ollama `qwen3.5:9b`, with optional runtime switching to any OpenAI-compatible cloud LLM and Tencent Cloud Flash ASR.

---

## Key Features

| Module | Capabilities |
|---|---|
| **Organization** | 3-level department tree, employee CRUD, department filtering, role & status management |
| **Meetings** | Meeting CRUD, 6-state lifecycle, participants, templates, audio/transcript uploads |
| **Files & Recording** | Multi-file upload with deduplication, tags, Range audio streaming, transcript preview, in-browser recording |
| **Minutes** | Structured manual editor, AI draft generation, version history, summary extraction, DOCX/PDF export |
| **Action Items (Todos)** | Dual-dimension workflow (`dispatch_status × status`), single/batch dispatch, reassign, overdue scan, list & board views |
| **AI Task Center** | Task state machine (including `PARTIAL_SUCCESS`), retries, artifacts & call logs, multi-file batch merge |
| **Notifications & Search** | In-app notifications, unread badge, global command palette search, operation audit logs |

See [docs/architecture.md](docs/architecture.md) and [docs/todo-workflow.md](docs/todo-workflow.md) for architecture diagrams and state machines.

---

## Architecture & Tech Stack

```mermaid
flowchart TB
    subgraph FE["Frontend · React 19 + TypeScript + Vite 8"]
        UI["Workspace (Meetings / Minutes / Todos / Calendar / Org / Inbox)"]
        TOOLS["In-Browser Recorder · Background Task Dock · Global Search"]
    end

    subgraph APP["Backend App · Spring Boot 3.3.5 + MyBatis-Plus 3.5.7 (Single JAR)"]
        API["REST API Layer (19 Web Components · Session Auth)"]

        subgraph BIZ["Core Business Layer (Works Independently Without AI)"]
            CORE["Meetings / Files / Org / Notifications / Audit / Search"]
            GATE["Human Confirmation Gate: Publish Minutes · Dispatch Todos · DOCX / PDF Export"]
        end

        subgraph AI["AI Orchestration Layer (Draft-Only)"]
            RUNNER["AiTaskRunner State Machine (Single File / Batch Merge)"]
            PIPE["MinutesPipeline (Correction · Summarization · Date & Assignee Resolution)"]
        end
    end

    subgraph MODELS["Local-First / Cloud-Optional AI Engines"]
        ASR["ASR: mlx-whisper (macOS) / faster-whisper (CPU) / Tencent Flash ASR"]
        LLM["LLM: Ollama qwen3.5:9b (Local) / OpenAI-Compatible Cloud API"]
    end

    subgraph DATA["Persistence & File Storage"]
        DB[("MySQL 8.4 (13 Core Tables)")]
        FS[("Local Audio & Attachments backend/uploads/")]
    end

    FE -->|"HTTP / JSON & Range Audio Stream"| API
    API --> CORE
    API --> GATE
    API -->|"Submit Async AI Task"| RUNNER

    RUNNER -->|"Transcribe Audio"| ASR
    RUNNER --> PIPE
    PIPE -->|"Structured Extraction"| LLM
    PIPE -.->|"Save as DRAFT"| GATE

    CORE --> DB
    GATE --> DB
    RUNNER --> DB
    CORE --> FS
    RUNNER -->|"Read Audio"| FS
```

> For detailed class-level layers, sequence diagrams, state machines, and the ER diagram, see [docs/architecture.md](docs/architecture.md).

| Layer | Choice |
|---|---|
| **Backend** | Java 17, Spring Boot 3.3.5, MyBatis-Plus 3.5.7, MySQL 8.4 (single Maven module, 141 main Java files) |
| **Frontend** | React 19, TypeScript 5.9, Vite 8, Tailwind CSS 4, TanStack Query 5, Zustand 5, Radix UI (39 TS/TSX files) |
| **ASR** | macOS: `mlx-whisper` (`whisper-large-v3-turbo`); Cross-platform: `faster-whisper`; optional Tencent Cloud Flash ASR |
| **LLM** | Default: Ollama `qwen3.5:9b`; optional OpenAI-compatible cloud endpoints |
| **Export** | Apache POI 6.0.0 (`.docx`), Apache PDFBox 3.0.8 (`.pdf`) |
| **Session** | BCrypt + `HttpSession` + `HttpOnly` cookie (demo-grade; see Security section) |
| **Testing** | JUnit 5 + Mockito + `@SpringBootTest` (35 test classes: 249 unit + 13 integration tests) |

> Vite builds directly into `backend/src/main/resources/static/` (configured in [frontend/vite.config.ts](frontend/vite.config.ts)), so the packaged Spring Boot JAR serves both backend APIs and frontend assets.

---

## Project Structure

```text
.
├── backend/                          # Spring Boot 3.3.5 + Maven backend
│   ├── pom.xml
│   ├── application-local.yml.example # Local DB password template
│   ├── asr/                          # Python ASR bridge scripts
│   │   ├── transcribe.py             # macOS Apple Silicon (mlx-whisper)
│   │   └── transcribe_faster.py      # Cross-platform CPU (faster-whisper)
│   └── src/
│       ├── main/java/com/zhanshuihua/meeting/
│       ├── main/resources/           # application.yml, MyBatis mapper, static build
│       └── test/java/                # Unit tests & MySQL integration tests
├── frontend/                         # React 19 + TypeScript + Vite 8 frontend
│   ├── src/
│   │   ├── pages/                    # Home, Meetings, Detail, Calendar, Todos, Org, Notify, Login
│   │   ├── components/               # Shell, RecorderBar, TaskDock, modals & UI primitives
│   │   ├── stores/                   # Zustand stores
│   │   ├── lib/                      # API client, QueryClient & utilities
│   │   └── types/                    # TypeScript types
│   ├── package.json
│   └── vite.config.ts
├── db/                               # MySQL schema, seeds, demo data & migrations
├── docs/                             # Up-to-date technical docs
│   ├── README.md
│   ├── architecture.md
│   └── todo-workflow.md
├── scripts/benchmark/                # Pure stdlib benchmark runner
├── test-audio/                       # Plain-text sample notes & evaluation rubric
├── .github/                          # CI, Gitleaks, Dependabot & Issue/PR templates
├── .env.example                      # Annotated environment variable template
├── start.sh / start.command          # macOS / Linux launcher
├── start.bat / start.ps1             # Windows launcher
├── LICENSE                           # MIT License (project original code only)
├── SECURITY.md                       # Security policy & deployment boundaries
├── CONTRIBUTING.md                   # Contribution guide
└── CHANGELOG.md                      # Release changelog
```

---

## Requirements

- **Core (required)**: JDK 17+, Maven 3.8+, MySQL 8.0/8.4, Node.js 20+ (22 recommended) for frontend builds.
- **Local AI (optional, macOS Apple Silicon recommended)**:
  - `ffmpeg`
  - Python 3.10+ venv with `mlx-whisper` (macOS Apple Silicon, `backend/asr/transcribe.py`) or `faster-whisper` (CPU, `backend/asr/transcribe_faster.py`)
  - [Ollama](https://ollama.com/) with `qwen3.5:9b` (`ollama pull qwen3.5:9b`)
- **Cloud alternative (optional)**: Configure `AI_LLM_PROVIDER=cloud` with an OpenAI-compatible endpoint in `.env`, or disable AI (`ai.enabled=false`) to run the core workflow standalone.

---

## Quick Start

### 1. Clone and configure

```bash
git clone https://github.com/zzlnz/java-meeting-minutes.git
cd java-meeting-minutes

cp .env.example .env
cp backend/application-local.yml.example backend/application-local.yml
# Edit both files with your local settings. Never commit real secrets.
```

### 2. Initialize MySQL

```bash
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS meeting_ai DEFAULT CHARACTER SET utf8mb4;"
cp db/create_user.example.sql db/create_user.local.sql
# Replace <LOCAL_DB_PASSWORD> in db/create_user.local.sql, then run:
mysql -uroot -p < db/create_user.local.sql

mysql -umeeting -p meeting_ai < db/schema.sql
mysql -umeeting -p meeting_ai < db/seed.sql
# Optional full demo dataset:
# mysql -umeeting -p meeting_ai < db/demo_dataset.sql
```

### 3. Launch

- **macOS / Linux**: `./start.sh` (supports `restart`, `stop`, `status`, `logs`; or double-click `start.command`)
- **Windows**: `start.bat` (supports `restart`, `stop`, `status`, `logs`)

Open `http://localhost:8080`. Health endpoint: `http://localhost:8080/api/health`.

---

## Build & Test

```bash
# Backend unit tests (no MySQL or model weights required)
cd backend && mvn -B test -Dtest='!*IntegrationTest,!*ServerTest'

# Backend package
cd backend && mvn -B -DskipTests package

# Frontend typecheck & production build
cd frontend && npm ci && npm run typecheck && npm run build

# Frontend dev server (proxies /api to localhost:8080)
cd frontend && npm run dev

# Full backend tests (requires local meeting_ai MySQL database)
cd backend && mvn -B test
```

> `PdfMinutesWriterTest` skips its font-dependent branch automatically based on whether CJK fonts exist on the host.

---

## Third-Party Acknowledgments & License Boundary

The **MIT License in this repository applies solely to original project code and documentation**. No third-party source code, model weights, or audio files are bundled. Users must install and download the following separately under their respective licenses:

- **[mlx-whisper](https://github.com/ml-explore/mlx-examples)** and **[faster-whisper](https://github.com/SYSTRAN/faster-whisper)**
- **Whisper model weights** (e.g. `mlx-community/whisper-large-v3-turbo`)
- **[Ollama](https://ollama.com/)** and **Qwen model weights** (e.g. `qwen3.5:9b`)
- **[FFmpeg](https://ffmpeg.org/)**
- Maven & npm dependencies (Spring Boot, MyBatis-Plus, Apache POI, Apache PDFBox, React, etc.)

---

## Privacy & Security

- Under the default local setup, all audio transcription and minutes extraction run entirely on your machine.
- Never commit real recordings, transcripts, API keys, database passwords, or local database files.
- **Important**: This project uses simplified demo-grade authentication (fallback `operatorId` parameters when no session is present and default demo password `123456` for seeded accounts). **Do not expose it directly to the public internet.** See [SECURITY.md](SECURITY.md).

---

## Known Limitations

- Speaker diarization is not included in the local Whisper pipeline.
- Todo reassignment/cancellation checks role and creator/dispatcher ownership without hierarchical department scoping.
- Audio benchmark samples are excluded from the public repository to keep it lean; see [test-audio/README.md](test-audio/README.md) for plain-text notes and rubrics.

---

## License

Original code is licensed under the [MIT License](LICENSE) (Copyright © 2026 zzlnz). Third-party libraries, plugins, and model weights remain under their respective licenses.
