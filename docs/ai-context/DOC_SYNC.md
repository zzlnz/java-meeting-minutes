# 文档同步手册（DOC_SYNC）

> 目的：让“代码改了、文档没改”在提交前就暴露，而不是等下一个 Agent 读到过期结论。
> 适用对象：所有后续 Agent / 开发者。
> 配套：[FACTS.md](FACTS.md)（数字基准）、`check-doc-drift.sh`（自动检查）。

## 1. 单一事实源

发生冲突时，优先级固定：

1. 当前工作区源码；
2. 当前数据库 `meeting_ai` 实际结构/数据；
3. `db/schema.sql`、`db/demo_dataset.sql` 等脚本；
4. [FACTS.md](FACTS.md)（只负责数字口径）；
5. `docs/ai-context/` 上下文文档（FACTS/DOC_SYNC + 六份核心文档）；
6. `README.md`、`docs/项目速览.md`、`docs/架构图.md` 等说明材料。

**代码是事实，文档是记忆。** 文档与代码冲突时改文档，不要按文档改代码。

## 2. 改动 → 文档映射

| 你改了什么 | 必须更新 | 可能连带 |
|---|---|---|
| 新增/删除 Java 类、包 | `FACTS.md` 的 `main_java_files`、`ARCHITECTURE.md` 文件清单/模块表 | `AGENTS.md` 快速定位 |
| 新增/删除测试类或用例 | `FACTS.md` 的 `test_classes/test_cases`、`TESTING.md` 测试口径 | `PROGRESS.md` 状态 |
| 新增/删除表、字段、索引 | `FACTS.md` 的 `db_tables`、`ARCHITECTURE.md` 数据模型、`db/schema.sql` + migration | `README.md` 功能/数据说明 |
| 新增/修改 REST 接口 | `ARCHITECTURE.md` API 清单、`FACTS.md` 的 `method_mappings/controllers` | 前端 `app.js`、`docs/待办派发工作流.md` |
| 改前端静态资源 | `FACTS.md` 的 `static_version`（三份 HTML 同步 bump） | `ARCHITECTURE.md` 前端结构 |
| 新增/推翻技术方案 | `DECISIONS.md` 新增 D-0xx，旧条目标“已废弃”不删除 | `ARCHITECTURE.md` |
| 功能完成/状态变化 | `PROGRESS.md`；有验证结果再写 `TESTING.md` | `README.md` 功能清单 |
| 改演示数据 | `FACTS.md` §4、`db/demo_dataset.sql`、`TESTING.md` | `README.md` §8（答辩件已出仓，提交前单独核对，不属本仓库同步范围） |
| 改权限/身份语义 | `ARCHITECTURE.md` §权限、`PROJECT.md`、`AGENTS.md` 不变量 | `docs/待办派发工作流.md` |

## 3. 每次任务的标准收尾

```bash
# 1. 改完代码/文档后，先自检数字
bash docs/ai-context/check-doc-drift.sh

# 2. 必须看到 PASS；FAIL 就改文档或改 FACTS，不能忽略
# 3. 再看一眼工作区，确认没有把临时文件/密码/上传物带进来
git status --short
git diff --stat
```

硬性要求：

1. `check-doc-drift.sh` 不通过，任务不算完成。
2. 不允许“先提交代码，文档下次补”；下次通常不会来。
3. 不允许把“计划中”写成“已完成”；验证结果只写进 `TESTING.md`。
4. 不允许在文档里写密码、Token、API Key、数据库连接密码。
5. 历史结论可以保留，但必须标“历史/已废弃”，不能与当前口径混在一起。

## 4. 检查脚本做了什么

`check-doc-drift.sh` 做四类检查：

1. **数字比对**：按 `FACTS.md` 的 `FACTS:CHECK` 区块，重新计算 Java 文件数、测试类/用例数、表数、Controller 数、方法映射数、静态版本、演示文件数；不一致直接 FAIL。
2. **静态版本一致性**：`app.html` / `demo.html` / `index.html` 三处 `?v=` 必须相同。
3. **过期表述扫描**：在核心文档里搜索已知会误导人的旧结论（如“84 个用例”“11 张表”“没有测试源码”“OrgController”“16 个 Controller”等），命中即 FAIL，并打印文件与行号。
4. **机器绝对路径**：`docs/ai-context/`、`README.md`、`项目进度说明.md` 里不允许出现 `/Users/...`、`C:\Users\...` 这类单机路径（历史证据已随 D-035 移至仓库同级 `../JAVA会议纪要-归档/`，不在扫描范围）。

它不是万能 lint：语义错误（比如权限描述写反）仍需人判断；但能挡住最常见的“数字/结构漂移”。

## 5. 可选：提交前自动跑

如果希望更硬，可在本地安装 pre-commit 钩子（不强制、不影响他人）：

```bash
cat > .git/hooks/pre-commit <<'EOF'
#!/usr/bin/env bash
set -e
bash docs/ai-context/check-doc-drift.sh
EOF
chmod +x .git/hooks/pre-commit
```

钩子只做检查，不改文件；如确认要绕过，用 `git commit --no-verify`，但要在提交说明里写清原因。

## 6. 常见漂移案例（都真实发生过）

| 案例 | 教训 |
|---|---|
| 文档写“9 个测试类/84 用例”，代码已 15/120 | 测试数量必须由脚本算，不靠记忆 |
| 文档写“11 张表”，实际 13 张 | 加表必须同步 `FACTS.md` 与数据模型 |
| 文档写“没有 `backend/src/test`”，实际已有集成测试 | 删除旧结论要彻底，不要只追加 |
| 文档写“AI 摘要截 300 字”，代码已统一 2000 | 决策变更要改 `DECISIONS.md` 原条目状态 |
| 文档写“无 Session”，实际已有 Session/Cookie + 拦截器 | 权限语义变化要同时改 ARCHITECTURE/PROJECT |
| 文档写 `OrgController/OrgService`，代码是 `Dept/User` | 类名以源码为准，图也要跟着改 |
| 文档写“CANCELLED 允许 MANAGER”，代码不允许 | 权限矩阵必须从 Service 校验反推 |
| 文档写“115 主源码/16 控制器/64 映射”，云端 LLM 合入后已 125/18/68 | 加接口连带改 `ARCHITECTURE.md` API 清单，不能只改 FACTS |
| 六份上下文写根目录 `/Users/<someone>/Desktop/...` | 文档一律用**相对仓库根**的路径；绝对路径换机即失效，`check-doc-drift.sh` 第 4 节会拦 |
| 文档写 `app.js` 约 3975 行，实际 4512 | 行数这类“软数字”也要跟着前端改动一起核，或改成引用 FACTS |
