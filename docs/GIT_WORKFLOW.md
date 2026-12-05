# Git 工作流与提交规范

> 项目：会议智记（`meeting-ai`）
> 适用：所有后续人工/Agent 修改。
> 目标：每次提交可读、可回滚、可验证；仓库历史不出现真实数据库密码、Token、上传录音或构建产物。演示固定密码仅限本地课程演示，不用于真实环境。

## 1. 分支模型

| 分支 | 用途 | 规则 |
|---|---|---|
| `main` | 可演示/可构建的稳定线 | 只接受已验证的合并/提交；不要直接堆半成品 |
| `feat/<short-name>` | 新功能 | 从 `main` 切出；完成后合回 |
| `fix/<short-name>` | Bug 修复 | 从 `main` 切出；只修一个问题 |
| `docs/<short-name>` | 文档/知识库 | 不混业务代码 |
| `chore/<short-name>` | 构建、依赖、脚本、仓库维护 | 不混业务逻辑 |

命名使用小写短横线，例如 `feat/manual-minutes-todos`、`fix/meeting-local-time`、`docs/ai-context`。

## 2. 提交信息格式

```text
<type>(<scope>): <summary>

Why:
- ...

What:
- ...

Verify:
- [x] mvn -B -DskipTests package
- [x] node --check backend/src/main/resources/static/app.js
- [x] GET /api/health
- [x] bash docs/ai-context/check-doc-drift.sh
- [x] 手工回归 ...

Refs:
- docs/ai-context/TESTING.md
```

### type

`feat` 新功能、`fix` 修复、`docs` 文档、`refactor` 重构、`test` 测试、`chore` 构建/依赖/脚本、`perf` 性能、`style` 格式（不改逻辑）。

### scope

`auth`、`org`、`meeting`、`file`、`minutes`、`todo`、`notify`、`ai`、`search`、`statistics`、`ui`、`db`、`docs`、`build`、`repo`。

### summary

- 中文或英文均可，但同一仓库保持一致；建议中文；
- 不超过 50 字；
- 用祈使/结果描述，不写“修改一下”“更新”这种无信息标题；
- 一个提交只做一件事；格式化与逻辑修改分开。

示例：

```text
feat(minutes): 支持摘要 AI 识别议题/决策/待办
fix(meeting): 结束会议自动记录本地时间
docs(ai-context): 建立项目上下文知识库
chore(repo): 初始化 Git 与提交规范
```

## 3. 提交前检查

1. `git status` 确认只包含本次改动；
2. `git diff --cached` 逐行看，避免把调试代码、临时文件、密码提交；
3. 跑 `mvn -B -DskipTests package`；
4. 改前端跑 `node --check backend/src/main/resources/static/app.js`；
5. 启动服务后 `GET /api/health`（涉及启动/配置/数据库时必做）；
6. 按 `docs/ai-context/TESTING.md` 第 7 节做对应手工回归；
7. 按 `docs/ai-context/DOC_SYNC.md` 更新受影响文档；结构/数字变化先改 `FACTS.md`；
8. 跑 `bash docs/ai-context/check-doc-drift.sh`，必须 PASS；
9. 更新 `PROGRESS.md` / `ARCHITECTURE.md` / `DECISIONS.md` / `TESTING.md` 中受影响的部分。

## 4. 禁止提交的内容

- `backend/application-local.yml` 及任何真实数据库密码；
- `db/create_user.local.sql`、`start.local.sh`、`.env`；
- `backend/uploads/`（可能含会议录音）；
- `backend/target/`、`*.jar`、`*.class`、日志；
- `.DS_Store`、IDE 配置、临时文本；
- 任何真实生产密码、Token、API Key、私钥；
- 演示 fixture 固定密码（如种子账号）必须标注“仅本地演示”，不得用于真实环境；仓库若公开，先替换/移除。

`application.yml` 只保留 `${DB_PASSWORD:}` 占位；本地密码从 `backend/application-local.yml` 读取，该文件已被 `.gitignore` 忽略。

## 5. 回滚与修复

- 未提交的改动：用 `git diff` 确认后 `git restore <file>`；
- 已提交但未推送：优先 `git revert <commit>`；不要对共享历史 `reset --hard`；
- 已推送：禁止 `push --force`，用 revert 保留审计链；
- 不要用删除文件/覆盖文件的方式“回滚”用户正在使用的数据。

## 6. 与 AI Agent 的约定

- Agent 修改前先读 `docs/ai-context/AGENTS.md`；
- 每个任务结束给出：改了哪些文件、验证命令、测试结果、未验证项；
- 未执行测试不得写成“通过”；
- 发现密码/Token 时先移除并告知用户，不要复制到提交信息或文档；
- 不擅自 `git init`、改历史、建远端；需要时先让用户确认（本仓库已初始化，后续按本规范执行）。

## 7. 首次基线

当前仓库的第一次提交是项目基线：`0a356b0 chore(repo): 初始化 Git 基线与提交规范`，包含：

- `backend/src` 源码与静态页面；
- `db/schema.sql`、`seed.sql`、`reset_demo.sql`、`migration_dispatch.sql`；
- `docs/` 与 `docs/ai-context/`；
- `README.md`、`start.sh`、`docs/reference/大作业选题.pdf`；3 段演示音频与 2 份会议笔记按课程要求保留在项目根目录。

基线提交后，任何修改都按上面的 type/scope 规范提交。
