# 文档索引

> 代码是事实来源；本目录放架构、评测、测试与项目记忆。数字口径统一看 [ai-context/FACTS.md](ai-context/FACTS.md)。
> 改完文档跑 `bash docs/ai-context/check-doc-drift.sh`，PASS 才算同步完成。

## 1. 先看这几份

| 文档 | 用途 |
|---|---|
| [项目速览](项目速览.md) | 10 分钟建立全局认识：定位、技术栈、主流程、目录、演示账号 |
| [架构图](架构图.md) | 一页看懂分层、数据流、AI 边界与权限边界 |
| [待办派发工作流](待办派发工作流.md) | `dispatch_status` 与 `status` 双维度状态机、确认/改派/执行规则 |
| [AI 评测报告](AI评测报告.md) | 3 段音频的转写耗时、抽取质量、规则兜底与三条工程硬规则 |

## 2. 项目记忆（给后续 Agent / 接手人）

| 文档 | 用途 |
|---|---|
| [AGENTS](ai-context/AGENTS.md) | 开发规范、修改前必读、业务不变量、完成定义 |
| [ARCHITECTURE](ai-context/ARCHITECTURE.md) | 模块、13 张表、API 清单、关键流程、权限矩阵、已知缺口 |
| [FACTS](ai-context/FACTS.md) | 所有数字基准（文件数、测试数、表数、演示数据） |
| [PROGRESS](ai-context/PROGRESS.md) | 做到哪、没做什么、风险清单、下一步 |
| [DECISIONS](ai-context/DECISIONS.md) | 为什么这么做、放弃了什么、待确认决策 |
| [TESTING](ai-context/TESTING.md) | 8 条 curl 验证、全链路测试、证据文件位置 |
| [PROJECT](ai-context/PROJECT.md) | 项目定义、角色权限、核心流程、不变量 |
| [DOC_SYNC](ai-context/DOC_SYNC.md) | 改代码/数据/测试后，哪些文档必须跟着改 |

## 3. 测试与评测

现行结论只看第 2 节的 [TESTING](ai-context/TESTING.md)；本节只留在仓的评测快照。

| 文档 | 用途 |
|---|---|
| [基线报告](基线报告.md) | 3 段音频的转写耗时与质量基线（2026-11-30），D-0xx 的日期推算证据 |
| [测试资料指针](testing/README.md) | 历史测试计划/用例/报告/证据/脚本的去向（已出仓） |

> 2026-12-07 起，`测试计划.md`、`测试用例.md`、`测试报告.md`、`待办便签优化验收.md`、`evidence/`、`scripts/` 已移至仓库同级 `../JAVA会议纪要-归档/docs/testing/`，不再随仓库分发，原因见 [DECISIONS.md](ai-context/DECISIONS.md) D-035。

## 4. 工程与协作

| 文档 | 用途 |
|---|---|
| [GIT_WORKFLOW](GIT_WORKFLOW.md) | 分支、提交信息、什么不能提交 |
| [团队协作规范](team/01-团队协作规范.md) | 角色、RACI、评审、DoR/DoD、红线 |

## 5. 参考素材

| 路径 | 说明 |
|---|---|
| [reference/大作业选题.pdf](reference/大作业选题.pdf) | 课程选题与要求 |
| [design-templates/index.html](design-templates/index.html) | UI 设计参考（blueprint / paper / tower）与页面截图，不是运行代码 |

## 6. 目录约定

- `ai-context/`：项目记忆，必须与代码同步。
- `testing/`：只剩一个指针 `README.md`；历史测试计划、用例、报告、脚本与证据已移至仓库同级 `../JAVA会议纪要-归档/docs/testing/`（见 D-035）。
- `adr/`：**产品与视觉**决策；技术选型与文档治理决策仍记在 `ai-context/DECISIONS.md`，不要两处各写一份。
- `team/`：团队协作规范。
- `reference/`：课程原始材料，只读。
- `design-templates/`：设计参考，不参与构建。
- `notes/`：过程开发笔记、待办清单、阶段总结与 API 费用记录。
- `../defense/`：期末答辩材料统一目录（`slides/` 放 HTML 演示 PPT 及配图，`report/` 放答辩报告与实测数据/图表，`archive/` 放历史报告归档）。
