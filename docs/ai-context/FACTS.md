# 事实快照（FACTS）

> 本文件是**文档里的数字基准**，不是架构说明。架构看 [ARCHITECTURE.md](ARCHITECTURE.md)，进度看 [PROGRESS.md](PROGRESS.md)。
> 最后核对：**2026-12-05（Asia/Shanghai）**
> 核对命令：`bash docs/ai-context/check-doc-drift.sh`
> 硬规则：任何会改变下面数字的代码改动，必须同步更新本文件；检查脚本不通过，不算完成任务。

## 1. 机器可核对项

<!-- FACTS:CHECK:BEGIN -->
main_java_files=115
test_classes=14
test_cases=118
db_tables=13
controllers=16
method_mappings=64
static_version=20261117e
demo_upload_files=5
<!-- FACTS:CHECK:END -->

## 2. 每项口径

| 键 | 含义 | 计算方式 |
|---|---|---|
| `main_java_files` | 后端主源码 Java 文件数 | `find backend/src/main/java -name '*.java' \| wc -l` |
| `test_classes` | 测试类数（`*Test.java`） | `find backend/src/test/java -name '*Test.java' \| wc -l` |
| `test_cases` | `@Test` 注解数 | `grep -r '@Test' backend/src/test/java \| wc -l` |
| `db_tables` | `db/schema.sql` 建表数 | `grep -c 'CREATE TABLE' db/schema.sql` |
| `controllers` | `@RestController` / `@Controller` 类数 | `grep -rlE '@RestController\|@Controller' backend/src/main/java \| wc -l` |
| `method_mappings` | 方法级 `@Get/Post/Put/Delete/PatchMapping` 数 | `grep -rhoE '@(Get\|Post\|Put\|Delete\|Patch)Mapping' backend/src/main/java \| wc -l` |
| `static_version` | 前端静态资源版本号 | `app.html` 中 `?v=` 的值，三份 HTML 必须一致 |
| `demo_upload_files` | 演示源文件副本数 | `backend/uploads/demo_*` 文件数 |

> `method_mappings` 只统计方法级映射，不含类级 `@RequestMapping`、原生 Servlet 与页面跳转路由；答辩口径的“接口数”以 `docs/testing/测试报告.md` 的黑盒检查点为准。
> `controllers=16` 的口径：13 个业务 RestController + 1 个页面 Controller（`PageController`）+ 2 个全局 Advice（`GlobalExceptionHandler`、`GlobalBindingConfig`）；不是 16 个业务控制器。

## 3. 测试口径

- **118 = 105 单元 + 13 集成**。
  - 单元：12 个类、105 个用例，证据 `docs/testing/evidence/unit-test-summary.txt`（2026-11-30）。
  - 集成：2 个类、13 个用例（`FullChainIntegrationTest` 9 + `WebComponentsServerTest` 4），真实 Spring 容器 + 真实 MySQL，类级事务回滚。
- 最近一次全量：**2026-12-02，`mvn test` 118/118 通过**（记录见根目录 `项目进度说明.md` §2.2）。
- 集成测试依赖本地 `meeting_ai` 库与可用的 `backend/application-local.yml`；CI/换机不能只靠内存库。
- 接口黑盒 114 项、Web 组件 14 项、UI 22 项（21 通过 + 1 Firefox 环境阻塞）、性能 5 场景，证据在 `docs/testing/`。

## 4. 演示数据口径

以 `db/demo_dataset.sql` 为准，标准演示态：

| 项 | 数量 |
|---|---|
| 部门 | 9 |
| 账号 | 6 |
| 会议 | 5（4 PUBLISHED + 1 MINUTES_PENDING） |
| 参会人 | 25 |
| 会议文件 | 5（3 音频 + 2 笔记） |
| 纪要 | 5（3 AI + 2 MANUAL） |
| 待办 | 48（28 AI + 20 MANUAL） |
| 站内信 | 63 |
| AI 任务 | 3（均 SUCCESS） |
| 审计 | 23 |
| 数据表 | 13 |

演示源文件：根目录 `会议音频1/2/3.mp3`、`会议笔记1/2.md`；固定副本在 `backend/uploads/demo_audio1~3.mp3`、`demo_note1~2.md`（当前已就位）。

> 行数以 `SELECT COUNT(*)` 为准；`information_schema.table_rows` 是 InnoDB 估算值（2026-12-05 曾估算为 31，真实 25），不能当事实。

## 5. 运行态（会变，不作为文档硬承诺）

- 2026-12-05 检查：**8080 未监听**，服务未启动。
- 启动：`./start.sh`；状态：`./start.sh status`；健康：`curl -s http://localhost:8080/api/health`，期望 `code=0`、`db=13`。
- 运行日志 `logs/app.log`，PID `.run/app.pid`（均在 `.gitignore`）。

## 6. 版本基线

- 当前分支 `main`；HEAD `0bf0226`（2026-12-05，基线提交）。
- 工作区 clean；基线标签 `baseline-2026-12-05`（171 个文件）。
- **文档以工作区代码为准**；提交前先看 `git status` / `git diff --stat`。

## 7. 文档同步

- 更新矩阵与检查流程见 [DOC_SYNC.md](DOC_SYNC.md)。
- 改了数字却不改本文件，`check-doc-drift.sh` 会直接报错。
