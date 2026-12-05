# 测试文档（TESTING）

> 快照日期：**2026-12-03**
> 原则：**只记录实际执行过的结果；未执行、无法执行、仅代码推断的，分别标注，绝不写成“通过”。**
> 数字口径见 [FACTS.md](FACTS.md)；完整的 142 条用例与历史证据见 `docs/testing/测试用例.md`、`docs/testing/测试报告.md`、`docs/testing/evidence/`。

## 1. 测试环境

| 项 | 值 |
|---|---|
| 机器 | MacBook Pro / Apple Silicon |
| 操作系统 | macOS |
| JDK | Java 17 |
| 构建 | Maven（本机可用 `/Users/zhanshuihua/tools/apache-maven-3.9.9/bin/mvn`） |
| 数据库 | MySQL 8.4，库 `meeting_ai`，13 张表 |
| 后端 | Spring Boot 3.3.5，端口 8080 |
| 前端 | 原生 HTML/CSS/JS，`http://localhost:8080/app.html` |
| ASR | `mlx-community/whisper-large-v3-turbo`（`ai.asr.provider=whisper`） |
| LLM | Ollama `qwen3.5:9b`（`http://127.0.0.1:11434`） |
| 测试数据 | 5 场演示会议（3 音频 AI + 2 笔记手工）；`backend/uploads/demo_*` 5 个文件 |
| 自动化测试 | **14 个测试类、118 个用例**（105 单元 + 13 集成）；2026-12-02 `mvn test` 118/118 |
| 集成测试依赖 | 真实 Spring 容器 + 真实 MySQL；需要 `backend/application-local.yml` |

## 2. 测试工具与命令

### 2.1 构建与单元/集成测试

```bash
cd "/Users/zhanshuihua/Desktop/javaee期末大作业/backend"
mvn -B test                 # 期望 118/118
mvn -B -DskipTests package  # 只编译打包
```

说明：

- 105 个单元测试用 Mockito 隔离依赖，不碰数据库。
- 13 个集成测试（`FullChainIntegrationTest` 9 + `WebComponentsServerTest` 4）启动真实 Spring 容器与真实 MySQL，类级 `@Transactional` 回滚；两个 Scheduler 用 `@MockBean` 替换。
- 批量原子性用例用 `Propagation.NOT_SUPPORTED` 观察真实回滚，finally 必须清理自提交数据。

### 2.2 前端语法

```bash
cd "/Users/zhanshuihua/Desktop/javaee期末大作业"
node --check backend/src/main/resources/static/app.js
node --check backend/src/main/resources/static/todo-sort.js
```

### 2.3 服务健康

```bash
curl -s http://localhost:8080/api/health
```

期望：`{"code":0,"message":"ok","data":{"app":"meeting-ai","time":"...","db":13}}`。

> 2026-12-03 00:34 检查：8080 未监听；启动用 `./start.sh`，状态用 `./start.sh status`。

### 2.4 数据库只读检查

```bash
mysql -umeeting -p meeting_ai
```

```sql
SHOW TABLES;                 -- 期望 13 张
SELECT COUNT(*) FROM meeting;         -- 5
SELECT COUNT(*) FROM meeting_file;    -- 5
SELECT COUNT(*) FROM meeting_minutes; -- 5
SELECT COUNT(*) FROM todo_item;       -- 48
SELECT COUNT(*) FROM notify_message;  -- 63
SELECT COUNT(*) FROM ai_task;         -- 3
```

不要明文写密码；交互式输入。

### 2.5 接口/UI/性能脚本

| 类型 | 位置 | 说明 |
|---|---|---|
| 接口黑盒 | `docs/testing/scripts/`、`docs/testing/evidence/api-test.*` | 114 个检查点 |
| Web 组件 | `docs/testing/scripts/verify_fixes.py`、`evidence/verify-fixes.log` | 14 项 |
| UI/兼容 | `docs/testing/evidence/ui-test.*` | 22 项（21 通过 + 1 Firefox 环境阻塞） |
| 性能 | `docs/testing/evidence/perf-*` | 5 场景（ab） |
| 前端排序单测 | `docs/testing/evidence/todo-sort-unit.log` | `todo-sort.js` 纯函数 |

## 3. 测试分层与范围

| 层级 | 数量 | 覆盖 | 说明 |
|---|---|---|---|
| 单元测试 | 105 | 日期解析、人名对齐、切块、会议/待办/纪要 Service、AI 任务、文件 Service、Controller | Mockito 隔离；不碰 DB |
| 集成测试 | 13 | 登录/建会/纪要/派发/执行/发布、AI 闸门、通知幂等、批量原子性、Web 组件 | 真实容器 + 真实 MySQL |
| 接口黑盒 | 114 | 认证、组织、会议、文件、纪要、待办、通知、AI、搜索、审计、可用性 | 脚本 + curl |
| Web 组件 | 14 | Servlet、Filter、Interceptor、Listener、Converter、Binder、redirect/forward、Session/Cookie | `verify_fixes.py` |
| UI/兼容 | 22 | 登录、工作台、会议、待办、组织、消息、搜索、录音、预览 | Chrome/Edge/WebKit；Firefox 1 项阻塞 |
| 性能 | 5 | 健康、会议列表、待办列表、搜索、登录 | P95 门限见 `docs/testing/测试报告.md` |
| 手工回归 | 按模块 | 状态机、权限负向、AI 降级、文件预览 | 见第 7 节 |

单元测试类与用例数：

| 测试类 | 用例数 |
|---|---|
| `AssigneeResolverTest` | 7 |
| `DateResolverTest` | 12 |
| `MinutesPipelineTest` | 2 |
| `TextChunkerTest` | 7 |
| `AiTaskServiceTest` | 8 |
| `FileServiceTest` | 20 |
| `MeetingServiceTest` | 8 |
| `MinutesServiceTest` | 7 |
| `TodoServiceTest` | 13 |
| `AuthControllerTest` | 5 |
| `MeetingControllerTest` | 8 |
| `TodoControllerTest` | 8 |
| **合计** | **105** |

集成测试：

| 测试类 | 用例数 | 重点 |
|---|---|---|
| `FullChainIntegrationTest` | 9 | 手动主链、AI 只产草稿、已发布只读、通知幂等、批量原子性、Web 组件 |
| `WebComponentsServerTest` | 4 | 原生 Servlet、健康检查、Cookie/Session、TraceFilter |

## 4. 当前验证结果（2026-12-02）

| 层级 | 结果 | 证据 |
|---|---|---|
| 单元测试 | 105/105 | `docs/testing/evidence/unit-test-summary.txt` |
| 集成测试 | 13/13 | `backend/target/integration-evidence/`、`项目进度说明.md` §2.2 |
| 全量 `mvn test` | **118/118** | 2026-12-02 执行记录 |
| 接口黑盒 | 114/114 | `docs/testing/evidence/api-test-summary.json` |
| Web 组件 | 14/14 | `docs/testing/evidence/verify-fixes.log` |
| UI/兼容 | 21/22（Firefox 1 项环境阻塞） | `docs/testing/evidence/ui-test-summary.json` |
| 性能 | 5/5 达标，Failed requests=0 | `docs/testing/evidence/perf-summary.json` |
| 演示库零污染 | 集成测试前后计数一致 | `项目进度说明.md` §2.2 |

## 5. 关键业务用例（按不变量）

> 历史 T-01~T-54 编号已合并到 `docs/testing/测试用例.md` 与 `docs/testing/测试报告.md`；本文只保留当前必须回归的关键项。

| ID | 用例 | 期望 | 证据/实现 |
|---|---|---|---|
| K-01 | 结束会议自动记录结束时间 | `end_time` = 点击时刻；创建/编辑不能覆盖 | `MeetingServiceTest`、`MeetingService.changeStatus` |
| K-02 | 已发布会议只读 | `PUT` 拒绝；页面无编辑入口 | `MeetingServiceTest`、`canEditMeeting` |
| K-03 | 已发布纪要只读 | `PUT` 拒绝；只能新建版本 | `MinutesServiceTest`、`MinutesService.update` |
| K-04 | 摘要上限 2000 | 超过拒绝/截断；AI 与手动一致 | `MinutesServiceTest`、`MinutesPipelineTest` |
| K-05 | AI 待办必须人工确认 | AI 待办 `DRAFT/need_review=1`；未派发不发通知 | `FullChainIntegrationTest`、`TodoService.createAiTodos` |
| K-06 | 重复派发 | 第二次返回 409；最终只有一条 `PENDING/DISPATCHED` | `TodoServiceTest`、`dispatchInternal` 条件更新 |
| K-07 | 执行动作归负责人 | 非 `assigneeId` 操作接单/开始/完成 → 403 | `TodoServiceTest`、`changeStatus` |
| K-08 | 改派 | 已派发可改派；重置 `PENDING`；新旧负责人都通知 | `TodoServiceTest`、`reassign` |
| K-09 | 取消权限 | 负责人/ADMIN/创建人/派发人；普通 MANAGER 非上述角色 → 403 | `TodoServiceTest`、`changeStatus` |
| K-10 | 逾期扫描 | 只扫 `DISPATCHED` 且 `PENDING/ACCEPTED/DOING` 且 `due_time < now` | `TodoServiceTest`、`scanOverdue` |
| K-11 | 通知幂等 | 同一 `user+type+biz_id` 只一条 | `FullChainIntegrationTest`、唯一索引 |
| K-12 | 批量派发原子性 | 任一条失败整批回滚 | `FullChainIntegrationTest` |
| K-13 | 上传不推进状态 | 上传录音/文字稿后会议状态不变 | `MeetingServiceTest`、`applyTranscript` |
| K-14 | AI 失败降级 | Ollama 不可用 → 任务 `FAILED`，业务仍可用 | 历史手工；最近未复跑 |
| K-15 | 文件预览 Range | `206 Partial Content`，可拖动进度条 | `FileServiceTest`、`FileController.preview` |
| K-16 | 文件权限 | 非 ADMIN/组织者/上传人 → 403 | `FileServiceTest`、`checkPermission` |
| K-17 | 登录会话 | 登录写 Session/Cookie；`/api/auth/session` 可恢复 | `AuthControllerTest`、`WebComponentsServerTest` |
| K-18 | 写请求身份 | 缺身份 400；身份不存在/停用 401 | `WebComponentsServerTest`、`LoginInterceptor` |
| K-19 | 全局搜索 | 四类结果；空关键字返回空；`%/_` 转义 | 接口黑盒 5/5 |
| K-20 | 演示库计数 | 5 会议/5 文件/5 纪要/48 待办/63 通知/3 AI 任务/23 审计 | `db/demo_dataset.sql`、`demo-data-check.log` |

## 6. 未验证 / 阻塞

- **Firefox 兼容**：自动化环境无 Firefox，22 项 UI 中 1 项阻塞；同页 Chrome/Edge/WebKit 正常。
- **AI 降级**：Ollama 停止/`ai.enabled=false` 的失败路径有代码与历史验证，最近构建后未复跑。
- **真实多人会议准确率**：未建立独立人工标注集，只报转写耗时/RTF，不报 CER/WER。
- **性能极限**：5 场景达标，但未做长时间压测/并发 AI 任务压测。
- **报告/说明书一致性**：任何演示数据改动后需人工逐项核对，当前无自动断言。

## 7. 回归清单（每次改代码后按需执行）

### 7.1 最小回归（任何后端改动）

1. `mvn -B -DskipTests package` 成功；
2. `mvn -B test` 118/118（至少跑受影响模块 + 集成测试）；
3. 启动服务，`GET /api/health` 返回 `code=0`、`db=13`；
4. `GET /api/meeting/page` 能返回列表；
5. 打开 `/app.html`，工作台/会议/待办/组织/消息五页能渲染；
6. 服务日志无启动异常/SQL 异常。

### 7.2 会议与纪要改动

1. 新建会议：开始时间必填，结束时间不显示，保存后 `DRAFT`、`end_time=NULL`；
2. 开始 → 结束：`end_time` 为实际时间，详情显示时长；
3. 非组织者编辑 → 403；已发布会议编辑 → 403；
4. 编辑地点为空 → 详情 `—`；
5. 手动纪要：仅保存草稿 / 保存并发布 / 新建版本 / 已发布只读；
6. 摘要 AI 识别：空摘要报错、2000 字上限、替换确认、结果不落库。

### 7.3 待办改动

1. AI/手动草稿 `DRAFT`，不通知；
2. 确认派发 → `DISPATCHED+PENDING`，负责人收到通知；
3. 重复派发 → 409；
4. 负责人接单/开始/完成；非负责人 → 403；
5. 改派 → 重置 `PENDING`，新旧负责人都收到通知；
6. 批量派发中途失败 → 事务回滚；
7. 逾期扫描只处理已派发且到期的任务；
8. 草稿“忽略” → `CANCELLED`，不变成逾期。

### 7.4 AI/文件改动

1. 有 transcript 时不重复转写；有音频时走 whisper；
2. 任务状态逐步落库，前端轮询能到 SUCCESS；
3. `ai_artifact` 有 TRANSCRIBE/SEGMENT/EXTRACT/MERGE/NORMALIZE 记录；
4. 归并失败能本地合并，不整体失败；
5. 日期只来自 `DateResolver`；负责人必须在白名单；
6. AI 待办落 `DRAFT`，不自动通知；
7. 批量预检 ≤10 文件/≤1GB/≤3h；部分失败 → `PARTIAL_SUCCESS`；
8. 文件预览 Range 206；文字稿可读；权限 403。

### 7.5 文档与数据

1. `bash docs/ai-context/check-doc-drift.sh` PASS；
2. 演示库计数符合 [FACTS.md](FACTS.md) §4；
3. `backend/uploads/demo_*` 5 个文件存在；
4. 报告/说明书/答辩 HTML 若引用数字，同步核对。

### 7.6 数据清理（只允许清理自己创建的测试数据）

1. 确认测试会议 ID / 待办 ID / 纪要 ID；
2. 先删子表：`todo_item`、`meeting_minutes`、`meeting_participant`、`meeting_file`、`ai_*`；
3. 再删 `meeting`；
4. 不要使用 `DELETE FROM meeting` 全表清空；不要碰演示会议 1–5，除非用户明确要求。

## 8. 测试结论

- **已验证**：数据库结构（13 表）、构建产物、会议状态机、纪要发布只读、待办派发/执行/改派、通知幂等、批量原子性、Web 组件、接口/UI/性能证据。
- **历史手工验证但最近未复跑**：AI 降级、部分 UI 交互、报告/说明书一致性。
- **未验证**：真实多人会议准确率、长时间并发压测、Firefox 兼容。
- **当前阻塞**：无代码阻塞；8080 未启动，演示前需 `./start.sh`。

> 任何后续 Agent 修改代码后，至少补做第 7.1 节；涉及对应模块时补做 7.2–7.5。测试结果更新到本文件，不要只写在聊天记录里。
