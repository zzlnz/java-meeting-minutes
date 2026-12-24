# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-12-25

### Added
- 首个公开规范化版本：完整前后端会议纪要与待办生成工作台（Spring Boot 3.3.5 + Java 17 + MyBatis-Plus 3.5.7 + MySQL 8.4 + React 19 + TypeScript 5.9 + Vite 8 + Tailwind CSS 4）。
- 支持纯本地 AI 流程（macOS `mlx-whisper` / 跨平台 `faster-whisper` + Ollama `qwen3.5:9b`），以及可选的 OpenAI 兼容云端大模型与腾讯云闪速 ASR 切换。
- 支持 AI 纪要草稿生成、人工确认派发闸门（`DRAFT` / `DISPATCHED` 双维度待办工作流）、纪要版本管理与 DOCX/PDF 导出、网页录音、多文件上传与站内信通知。
- 新增完整工程底座：MIT `LICENSE`、中英双语 `README.md` / `README.en.md`、`.env.example`、`SECURITY.md`、`CONTRIBUTING.md`、`.gitattributes`、`.editorconfig` 与 `.github/` 自动化模板。
- 新增 GitHub Actions CI（后端单元测试、前端类型检查/构建/`npm audit`、Gitleaks 密钥扫描）及 Dependabot 安全更新配置。

### Changed
- 归档并清理课程答辩材料、大体积音频文件与过期过程文档，消除文档与实际技术栈（React 19 + Vite 8、249 项单元测试）之间的漂移。
- 更新 `docs/architecture.md`、`docs/todo-workflow.md` 与 `docs/README.md` 使其与源码一致；修正 `scripts/benchmark/run_benchmark.py` 中示例会议笔记的相对路径。

### Security
- 清洗历史提交中的敏感测试脚本（曾含本机 MySQL 默认口令）及课程大文件/音视频记录，`.git` 体积由约 157 MB 缩减至约 1.3 MB。
- 强化 `.gitignore`，严格拦截 `_archive_local/`、`.env*`（放行 `.env.example`）、私钥、云服务凭证、本地上传音频与模型权重文件。
