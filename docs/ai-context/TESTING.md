# 测试文档（TESTING）

> 快照日期：2026-11-14
> 原则：**只记录实际执行过的结果；未执行、无法执行、仅代码推断的，分别标注，绝不写成“通过”。**

## 1. 测试环境

| 项 | 值 |
|---|---|
| 机器 | MacBook Pro / Apple Silicon（现有评测记录为 M1 Pro 32GB） |
| 操作系统 | macOS |
| JDK | Java 17 |
| 构建 | Maven（项目提供 `mvn` 命令；历史构建使用 `-DskipTests package`） |
| 数据库 | MySQL 8.4，库 `meeting_ai`，当前实际 13 张表 |
| 后端 | Spring Boot 3.3.5，端口 8080 |
| 前端 | 原生 HTML/CSS/JS，浏览器访问 `http://localhost:8080/app.html` |
| ASR | `mlx-community/whisper-large-v3-turbo`（`ai.asr.provider=whisper`） |
| LLM | Ollama `qwen3.5:9b`（`http://127.0.0.1:11434`） |
| 测试数据 | 演示录音 `assets/会议录音.mp3`（70.7 秒，单人朗读）；当前数据库另有工作数据 |
| 自动化测试 | 9 个测试类、84 个用例；`mvn test` 全通过（2026-11-14） |

## 2. 测试工具与命令

### 2.1 构建

```bash
cd "/Users/zhanshuihua/Desktop/javaee期末大作业/backend"
mvn -s /tmp/maven-settings.xml -B -DskipTests package
```

说明：`-DskipTests` 只编译、不跑测试；提交前先跑 2.1.1 的单元测试。

### 2.1.1 单元测试

```bash
cd "/Users/zhanshuihua/Desktop/javaee期末大作业/backend"
mvn -B test
```

当前 9 个测试类：`DateResolverTest`、`AssigneeResolverTest`、`TextChunkerTest`、`MeetingServiceTest`、`TodoServiceTest`、`MinutesServiceTest`、`AiTaskServiceTest`、`FileServiceTest`、`MinutesPipelineTest`。
本机 PATH 无 `mvn` 时可用 IDEA 内置：`/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin/mvn`。

### 2.2 前端语法

```bash
cd "/Users/zhanshuihua/Desktop/javaee期末大作业"
node --check backend/src/main/resources/static/app.js
```

### 2.3 服务健康

```bash
curl -s http://localhost:8080/api/health
```

期望：`{"code":0,"message":"ok","data":{"app":"meeting-ai","time":"...","db":11}}`。

> 2026-11-14 17:10 前检查：8080 无监听；17:10 启动最新 jar 后恢复，17:12 健康检查通过，见 T-16。

### 2.4 数据库只读检查

```bash
mysql -umeeting -p meeting_ai
```

进入后执行：

```sql
SHOW TABLES;
SELECT COUNT(*) FROM meeting;
SELECT COUNT(*) FROM meeting_minutes;
SELECT COUNT(*) FROM todo_item;
SELECT id,title,status,start_time,end_time,location FROM meeting ORDER BY id;
```

不要把密码写进脚本/文档；交互式输入。

### 2.5 API 手工点测

- 用 `curl` 或浏览器开发者工具；登录后用返回的 `UserVO.id` 作为 `userId` / `operatorId`。
- 业务错误通常返回 HTTP 200 + `code != 0`；判断 `code`，不要只看 HTTP 状态。
- 测试数据用临时会议/待办，记录 ID；清理时只删除自己创建的记录。

## 3. 测试范围

| 范围 | 是否覆盖 | 说明 |
|---|---|---|
| 登录（BCrypt） | 手工 | 登录页/演示页 |
| 组织架构 CRUD | 手工 | 部门树、员工分页 |
| 会议创建/编辑/状态 | 手工 + 数据 | 时间、地点、参会人 |
| 手动纪要 | 手工 | 摘要/议题/决策/待办、草稿/发布/版本 |
| 摘要 AI 识别 | 手工 | 只填表单、不落库 |
| AI 流水线 | 历史 + 数据 | 4 条 `ai_task SUCCESS` |
| 待办派发/执行 | 手工 | 草稿、派发、接单、开始、完成、改派 |
| 通知/审计 | 手工 + 数据 | 站内信、`operation_log` |
| 自动化回归 | 8 类 / 75 用例 | 日期解析、人名对齐、长文本切块、会议/待办/纪要核心规则、AI 任务查询、文件解析/预览、边界与并发 |
| 权限负向 | 手工 + 单测 | 会议编辑/删除/状态、待办更新/删除、数据范围（T-28–T-30） |
| 性能/并发 | 部分覆盖 | 并发派发 10 请求：1 成功、9 冲突；会议状态并发与 AI 线程池未压测 |

## 4. 测试用例与结果

> 状态定义：
> - **通过（历史手工）**：此前构建上实际点测成功，最近构建后未复跑；
> - **通过（当前数据）**：当前数据库/构建产物能直接证明；
> - **部分通过**：主路径通过但有异常/未覆盖分支；
> - **未执行**：本次未跑；
> - **失败/阻塞**：实际失败或环境不可用。

| ID | 用例 | 步骤/输入 | 期望 | 实际结果 | 状态 | 证据 |
|---|---|---|---|---|---|---|
| T-01 | 后端构建 | `mvn -DskipTests package` | BUILD SUCCESS，生成 jar | 历史构建成功；最新 jar 时间约 2026-11-14 08:31 | 通过（历史） | `backend/target/meeting-ai-0.0.1-SNAPSHOT.jar` |
| T-02 | 前端语法 | `node --check app.js` | 无语法错误 | 历史通过 | 通过（历史） | 命令输出 |
| T-03 | 数据库结构 | `SHOW TABLES` | 11 张表；核心字段存在 | 实际 11 张；`meeting.start_time NOT NULL`、`end_time NULL`、`todo_item.dispatch_status` 存在 | 通过（当前数据） | `information_schema` 查询 |
| T-04 | 新建会议不填结束时间 | 打开新建会议 | 无结束时间输入框；提示自动记录；提交后 `end_time=NULL`、`status=DRAFT` | 历史 UI 点测通过；代码 `create` 强制 null | 通过（历史） | `app.js openMeetingModal`、`MeetingService.create` |
| T-05 | 结束会议自动记录 | 创建临时会议 → 开始 → 结束 | `end_time` = 点击结束的实际时间；详情显示 | 历史临时会议 `end_time=08:32:44`；当前会议 11 `end_time=08:38:33` | 通过（当前数据） | `meeting` 表会议 11 |
| T-06 | 开始时间本地时区 | 新建会议默认开始时间 | 本地时间（如 08:32），不是 UTC（00:32） | 历史 UI 默认 `08:32`；当前会议 11/12 为 `08:38`/`08:46`；会议 10 为 `00:37`（异常历史数据） | 部分通过 | `app.js localDateTimeValue`；`meeting` 表 |
| T-07 | 非组织者改会议 | `PUT /api/meeting/1?userId=2`（2 非组织者） | 403/业务错误；不改数据 | 历史 API 实测返回 403 | 通过（历史） | 历史接口响应 |
| T-08 | 开始时间晚于实际结束 | 编辑已结束会议，start 晚于 end | 400/业务错误 | 历史 API 实测返回 400 | 通过（历史） | `MeetingService.update` |
| T-09 | 地点清空 | 编辑会议，location 传空串 | 落库 `NULL`；详情显示 `—` | 历史 API 实测可清空 | 通过（历史） | `trimToNull` |
| T-10 | 已发布会议只读 | `PUT` 已发布会议 | 403；页面无编辑入口 | 代码明确；历史页面点测 | 通过（历史） | `MeetingService.update`、`canEditMeeting` |
| T-11 | 手动纪要保存草稿 | 摘要+议题+决策+待办，点「仅保存草稿」 | 纪要 `DRAFT`；会议 `MINUTES_PENDING`；手动待办 `DRAFT`；不发通知 | 历史 UI 点测通过；当前 DB 有手动纪要 3/6/2 | 通过（历史） | `meeting_minutes`、`todo_item` |
| T-12 | 手动纪要保存并发布 | 点「保存并发布」 | 纪要 `PUBLISHED`；会议 `PUBLISHED`；通知组织者/参会人 | 历史 UI 点测通过 | 通过（历史） | `MinutesService.publish` |
| T-13 | 已发布纪要不可改 | `PUT` 已发布纪要 | 业务错误“已发布不能再改” | 代码明确；历史点测 | 通过（历史） | `MinutesService.update` |
| T-14 | 摘要 AI 识别 | 填摘要 → 点 AI 识别 | 返回 `topics/decisions/todos`；只填表单；不落库 | 历史 UI 点测通过；权限/空摘要/2000 字校验由代码明确 | 通过（历史） | `MinutesSummaryAiService`、`app.js #aiExtract` |
| T-15 | AI 任务成功 | 上传录音 → 创建任务 → 轮询 | 状态到 SUCCESS；生成纪要草稿+AI 待办草稿 | 当前 `ai_task` 4 条 SUCCESS；会议 12 纪要 9 DRAFT、待办 20–23 DRAFT | 通过（当前数据） | `ai_task`、`meeting_minutes`、`todo_item` |
| T-16 | 服务健康 | `curl /api/health` | `code=0`，`db=11` | 2026-11-14 17:10 启动最新 jar；17:12 返回 `{"code":0,...,"db":11}` | 通过（当前运行） | `/api/health` 响应；8080 已监听 |
| T-17 | 手动待办派发 | 创建手动待办草稿 → 确认派发 | `DISPATCHED+PENDING`；负责人收到通知 | 历史 UI 点测通过；当前会议 2 有手动待办 `PENDING` | 通过（历史） | `todo_item` 行 5 |
| T-18 | AI 待办人工闸门 | AI 生成后查看待办 | `DRAFT/need_review=1`；未确认不通知 | 当前会议 12 的 20–23 行为 `DRAFT`、`need_review=1` | 通过（当前数据） | `todo_item` |
| T-19 | 接单/开始/完成 | 负责人操作待办 | `PENDING → ACCEPTED → DOING → DONE`；非负责人 403 | 历史 UI 点测；当前会议 1 有待办 `DOING` | 通过（历史） | `TodoService.changeStatus`、`todo_item` |
| T-20 | 改派 | 已派发任务换负责人 | 重置 PENDING；新旧负责人都收到通知 | 历史 UI 点测；未在最近构建后复跑 | 通过（历史） | `TodoService.reassign` |
| T-21 | 批量派发 | 勾选多条 AI 草稿 | 逐条派发；无负责人置灰；返回 count | 历史 UI 点测；未在最近构建后复跑 | 通过（历史） | `app.js openBatchConfirm` |
| T-22 | 逾期扫描 | `POST /api/todo/scan-overdue` | 到期且已派发的转为 OVERDUE | 历史点测；当前待办 9 为 `OVERDUE` | 通过（历史） | `TodoService.scanOverdue` |
| T-23 | 站内信 | 派发/发布后查看消息中心 | 未读、可标记已读、全部已读 | 历史 UI 点测；DB 有 39 条 | 通过（历史） | `notify_message` |
| T-24 | 审计 | 派发/发布/状态变更后查 `operation_log` | 有对应 module/action | 当前 DB 34 条 | 通过（当前数据） | `operation_log` |
| T-25 | AI 关闭/模型失败降级 | 停 Ollama 或 `ai.enabled=false` | 任务 FAILED，业务仍可用 | 历史设计验证；最近未复跑 | 未验证 | `LlmClient` 异常路径 |
| T-26 | 自动化测试 | `cd backend && mvn test` | 测试类全部通过 | 2026-11-14 21:56 复跑：9 个测试类、84 个用例，`Tests run: 84, Failures: 0, Errors: 0, Skipped: 0`；此前 21:05 为 75 个用例 | 通过（当前） | `backend/src/test/java/**` |
| T-27 | Git 追溯 | `git log --oneline` | 有提交历史 | 2026-11-14 已初始化 `main`，基线提交 `0a356b0`；历史起点晚于项目早期改动 | 通过（当前） | `git status` / `git log` |
| T-28 | 会议权限负向（删除/状态） | `DELETE` / `status` 不带或带错误 `operatorId` | 缺少操作人 400；非组织者 403 | 2026-11-14 19:25 实测：无 `operatorId` → `code=400 缺少操作人`；EMPLOYEE 4 操作 organizer=1 的会议 10 → `code=403`；组织者 4 对临时会议 14 开始/取消成功，非组织者 6 改状态/删除 → 403，组织者删除成功、随后查询 404 | 通过（当前运行） | `MeetingController`、`MeetingService` |
| T-29 | 待办更新/删除权限 | `PUT/DELETE /api/todo/{id}` 不带或带错误 `operatorId` | 缺少操作人 401；非本人 403 | 2026-11-14 19:25 实测：待办 27（creator=1）无 `operatorId` → `code=401 操作人不存在`；EMPLOYEE 4 → `code=403`；临时待办 28 由创建人 4 更新/删除成功，删除后查询 404 | 通过（当前运行） | `TodoController`、`TodoService` |
| T-30 | 数据范围 | 普通员工打开待办“全部” | 只应看到本人相关 | 2026-11-14 19:25 实测：不传 `viewerId` 全量 24；EMPLOYEE 王五(4) 6 条且全部为负责人/创建人/派发人；刘洋(6)、丁总(8) 0 条；ADMIN(1)、MANAGER(2) 24 条。部门范围未实现 | 通过（当前运行） | `TodoService.page`、`renderTodos` |
| T-31 | 页面最小回归 | 打开 `/app.html`，依次切会议/待办/组织/消息；开会详情；点新建会议 | 四页可渲染；详情显示时间/地点；新建弹窗无结束时间输入、开始时间本地 | 2026-11-14 17:12–17:15 实际点测：四页正常；会议 12 详情显示 `08:46`/结束“未记录”/地点“会议室”；新建弹窗开始时间 `2026-11-14T17:12`、结束输入 0 个；取消可关闭；控制台无报错 | 通过（当前运行） | 浏览器快照、`bu.js` 输入值、`bu.console_messages()` |
| T-32 | 核心读接口 | `GET /api/meeting/page`、`/api/dept/tree`、`/api/todo/summary?userId=1`、`/api/notify/unread-count?userId=1` | 均 `code=0`，数据非空/结构正确 | 实际：会议 `total=7`；部门树 2 个根；待办汇总 `draft=4,total=20`；未读 2 | 通过（当前运行） | 接口 JSON 响应 |
| T-33 | 上传不推进状态 | DRAFT 会议上传 txt 后查详情 | 状态仍 `DRAFT`，`hasTranscript=true` | 2026-11-14 19:49 实测：临时会议 16 上传前 `DRAFT/False`，上传后 `DRAFT/True`；随后删除会议成功 | 通过（当前运行） | `MeetingService.applyTranscript` |
| T-34 | 结束会议自动待确认 | 会议已有 DRAFT 纪要时点结束 | 直接进入 `MINUTES_PENDING` | 单测 `MeetingServiceTest.finishingWithDraftMinutesEntersPending` 通过；未造接口数据，避免留下不可删会议 | 通过（单测） | `MeetingService.changeStatus` |
| T-35 | AI 进度恢复 | `GET /api/ai/task/latest?meetingId=13` | 返回最近任务；前端进详情自动恢复 | 实测返回 `taskNo=a71f…`、`status=SUCCESS`、`progress=100`；页面回归无控制台错误 | 通过（当前运行） | `AiTaskService.latest`、`restoreAiProgress` |
| T-36 | 危险操作确认 | 结束/取消会议、发布纪要、取消待办 | 弹出二次确认，取消不执行 | 代码路径已接入 `confirmDanger`；页面回归只展开「更多操作」，未执行破坏性点击 | 已实现（未做破坏性实测） | `onViewClick` |
| T-37 | 待办页签 | 打开待办中心 | 三页签且默认「待我处理」 | 2026-11-14 19:50 浏览器实测：`待我处理 0 / 我发起的 6 / 全部 24`，默认选中待我处理，无空白 | 通过（页面回归） | `renderTodos` |
| T-38 | 工作台 | 登录后进工作台 | 待我处理、我发起的待确认、会议下一步 + 四个统计卡 | 2026-11-14 19:50 浏览器实测：三块区域和四统计卡正常；进入会议 15 详情显示「下一步：结束会议」横幅 | 通过（页面回归） | `renderHome`、`nextAction` |
| T-39 | 文件批量上传与检索 | 临时会议 19 上传 2 个 txt，改标签后按标签/分类检索 | 上传成功；标签可更新；筛选结果正确 | 2026-11-14 20:14 实测：`ids=[1,2]`、`total=2`；标签改为「周会,重要」后按周会检索 `total=1`；`category=TEXT` `total=2` | 通过（当前运行） | `FileController`、`FileService` |
| T-40 | 文件删除与批量删除 | 单删一个、再批量删除剩余 | 记录与磁盘文件删除；列表数量递减 | 实测单删后剩 1，批删返回 `count=1`；随后删除临时会议 19 | 通过（当前运行） | `FileService.delete/batchDelete` |
| T-41 | 文件权限 | 非组织者上传文件 | 403 | `POST /api/file/upload?meetingId=10&uploadedBy=4` → `code=403 只有管理员、会议组织者或上传人可以管理文件` | 通过（当前运行） | `FileService.checkPermission` |
| T-42 | 组织权限 | 无操作人/普通员工维护部门与员工 | 401/403 | `POST /api/dept` 无 `operatorId` → 401；`operatorId=4` → 403；`POST /api/user?operatorId=4` → 403 | 通过（当前运行） | `DeptService`、`UserService` |
| T-43 | 建表自检 | 启动后查 `/api/health` 与文件列表 | 表存在，接口可用 | `/api/health` 返回 `db=12`；`GET /api/file/page?meetingId=1` 返回 `code=0`、`total=0` | 通过（当前运行） | `MeetingFileSchemaInitializer` |
| T-44 | 文件管理页面 | 打开会议 17 详情、待办中心 | 文件卡片、筛选、空状态、无控制台错误 | 浏览器实测：文件卡片含上传/删除按钮、三类筛选与空状态；待办中心正常；console 无报错 | 通过（页面回归） | `renderFilesCard` |
| T-45 | 组织编辑与删除 | 创建临时部门→改名称/排序并清空负责人→普通员工改→删除 | 负责人可清空；非 ADMIN 403；删除成功 | 2026-11-14 20:24 实测：部门 11 更新后 `leader=None`、`sort=9`；`operatorId=4` 更新 → 403；删除成功 | 通过（当前运行） | `DeptService.update/delete` |
| T-46 | 全链路（真实解析） | 临时会议 21 上传 txt → 解析 → 派发 → 通知 | 纪要/议题/决策结构化；待办自动分配；派发后收到站内信 | 2026-11-14 20:23 实测：任务 `SUCCESS`（12.7s）；纪要 `AI/DRAFT`，摘要含结论，议题/决策各 1 条；AI 待办自动分配陈志强；派发王五后 `TODO_ASSIGNED bizId=33`；页面显示文件「已解析」、AI 摘要、待办负责人王五 | 通过（当前运行） | `FileService.parse` → `AiTaskRunner` → `TodoService.dispatch` → `NotifyService` |
| T-47 | 异步任务事务触发 | 解析接口在事务内创建任务 | 事务提交后任务开始执行 | 修复前任务一直 `QUEUED`、`startedAt=null`；改为 `afterCommit` 触发后 3 秒进入 `EXTRACTING`，12.7 秒 `SUCCESS` | 通过（当前运行） | `AiTaskService.trigger` |
| T-48 | 录音全链路（ASR） | 临时会议 22 上传 mp3 → 解析 | ASR 转写 + 结构化纪要 + 待办草稿 | 2026-11-14 20:26 实测：任务 `SUCCESS`（26.6s，含 TRANSCRIBING）；文件 `AUDIO/SUCCESS`；会议 `DRAFT` 且 `hasTranscript=true`；纪要 `AI/DRAFT`，摘要 200+ 字、议题 2、决策 2；待办 4 条 `AI/DRAFT`。会议无参会人，姓名不在白名单，故待办待指派（符合人名白名单规则） | 通过（当前运行） | `FileService.parse` → `TranscribeService` → `MinutesPipeline` |
| T-49 | 并发重复派发 | 10 个并发请求派发同一草稿 | 只有 1 个成功，其余 409 | 2026-11-14 20:36 实测：修复前所有请求进入业务逻辑；条件更新后 `{code=0:1, code=409:9}`，最终 `PENDING/DISPATCHED` 唯一 | 通过（当前运行） | `TodoService.dispatchInternal` |
| T-50 | 演示数据重置 | 执行 `db/demo_dataset.sql` 后查行数与页面 | 清空后 10 表为 0；落库 5/18/2/2/7/7/2/3/2/6 | 2026-11-14 20:49 实测：清空校验全部 0；落库 meeting=5、participant=18、file=2、minutes=2、todo=7、notify=7、ai_task=2、ai_artifact=3、ai_call_log=2、operation_log=6；接口与页面 5 项验证通过 | 通过（当前运行） | `db/demo_dataset.sql` |
| T-51 | 录音/文字稿预览 | 打开会议 3 → 点文件名/预览 → 播放、关闭；`curl` 预览接口 | 弹窗非全屏，含音频播放器与文字稿；遮罩可关闭；Range 返回 206 | 2026-11-14 21:15 实测：`GET /api/file/3/preview` 返回 `200 audio/mpeg`、`Content-Length=2828010`；`Range: bytes=0-1023` 返回 `206`、`Content-Range: bytes 0-1023/2828010`、1024 字节；`GET /api/file/3/text` 返回转写全文。浏览器实测：assets/会议录音.mp3 弹窗含播放器（0:00/1:10）与文字稿，点遮罩关闭；asr_test.txt 弹窗仅显示文本内容 | 通过（当前运行） | `FileController.preview/text`、`app.js previewFile` |
| T-52 | 跨页面任务持久化 | 插入临时运行中任务 → 首页显示 Dock → 切待办中心 → 任务转 SUCCESS → 点结果卡 | Dock 跨页面常驻；不刷新也能更新完成；可跳会议详情 | 2026-11-14 21:18 实测：`GET /api/ai/task/running` 返回 `产品需求评审/EXTRACTING/70%`；首页右下角 Dock 显示「产品需求评审 · 要点抽取 · 70%」，切到待办中心仍常驻；后台置 `SUCCESS` 后 60 秒内卡片变为「解析完成，点击查看结果」，点击跳转 `#meeting/3`。临时任务已删除 | 通过（当前运行） | `AiTaskController.running`、`app.js trackTask/renderTaskDock` |
| T-53 | 批量预检与批量解析 | 临时会议 6 上传 2 个 txt → `batch-precheck` → `batch-parse` → 轮询 | 预检返回 2 个可用文件、总大小、预计耗时；任务 2/2 成功并生成一份草稿 | 2026-11-14 21:52 实测：预检 `eligible=2`、`totalSize=335`、`estimatedText=约 1 分钟`；任务 `SUCCESS`、`batchSucceeded=2`、`costMs≈30s`、`currentFile=null`；纪要 `v1` 来源含两个文件；待办 3 条自动分配张三/李四/王五 | 通过（当前运行） | `FileService.batchPrecheck/batchParse`、`AiTaskRunner.runBatch` |
| T-54 | 批量UI全流程 | 会议 7 两个 txt（含 JWT/Session 矛盾）→ 全选 → 预检 → 开始生成 → 完成 | 预检弹窗、Dock 批量进度、逐文件状态、来源标签、冲突区、编辑保存 | 2026-11-14 22:00 实测：预检显示 2 文件/322 B/约 1 分钟；Dock 从 `0/2` 到 `2/2`，文件行变为排队中/抽取中/已解析；完成后纪要卡片显示「批量生成」徽章、来源 `batch-a.txt`/`batch-b.txt`、冲突待确认 1 条（鉴权方案：JWT vs Session，双方来源正确）；编辑摘要并「仅保存草稿」后来源与冲突仍保留。临时会议已清理 | 通过（当前运行） | `app.js openBatchParseModal/renderTaskDock/syncFileCard/minutesContentHtml` |

## 5. 历史 AI 评测（不是本次回归）

来源：`docs/基线报告.md`、`docs/AI评测报告.md`，测试日期 2026-11-13，样本为 70.7 秒单人朗读录音。

| 指标 | 结果 | 说明 |
|---|---|---|
| 原始 CER | 8.87%（18/203） | whisper 原始转写 |
| 术语纠错后 CER | 2.46%（5/203） | `TranscriptCorrector` + initial prompt |
| 待办召回 | 4/4 | 小样本 |
| 待办内容正确 | 4/4 | 小样本 |
| 负责人准确 | 基线 3/4；系统内 4/4 | 术语纠错后改善 |
| 日期（模型直出） | 0/4 | 全部 +1 天，已改代码换算 |
| 日期（代码换算） | 4/4 | `DateResolver` |
| 决策 | 2/2 | 小样本 |
| 端到端耗时 | 18.1–32.2 s | 70 秒音频，M1 Pro |

> 这些是**小样本、单人朗读、安静室内**的乐观基线；不能当作真实多人会议准确率，也不能当作最近构建的回归结果。

## 6. 已发现的测试环境/数据问题

1. **8080 已恢复（2026-11-14 17:12）**：此前检查时未运行；现已用最新 jar 启动，健康检查通过。若终端/机器重启，需要重新启动。
2. **会议 10 开始时间异常**：`2026-11-14 00:37:00`，呈 UTC 形态；代码已改本地时间，但这条数据来源未记录，不能自动判定/修改。
3. **会议 4/5 结束时间为 NULL 但已发布**：旧逻辑没有记录，详情只能显示“未记录”，不能补造时间。
4. **会议 12 `MINUTES_PENDING` + `end_time=NULL`**：AI 上传转写把会议推进到纪要待确认，未经过 `FINISHED`；见 PROGRESS B5。
5. **当前库是工作数据**：7 场会议（含标题「1」「2」「3」「4」「5」）、7 条纪要、20 条待办；不是 README 描述的“两场干净答辩数据”。

## 7. 回归测试清单（每次改代码后按需执行）

### 7.1 最小回归（任何后端改动）

1. `mvn -B -DskipTests package` 成功；
2. 启动服务，`GET /api/health` 返回 `code=0`、`db=11`；
3. `GET /api/meeting/page` 能返回列表；
4. 打开 `/app.html`，会议/待办/组织/消息四个页面能渲染；
5. 查看服务日志无启动异常/SQL 异常。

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

### 7.4 AI 改动

1. 有 transcript 时不重复转写；有音频时走 whisper；
2. 任务状态逐步落库，前端 2 秒轮询能到 SUCCESS；
3. `ai_artifact` 有 TRANSCRIBE/SEGMENT/EXTRACT/MERGE/NORMALIZE 记录；
4. 归并失败能本地合并，不整体失败；
5. 日期只来自 `DateResolver`；负责人必须在白名单；
6. AI 待办落 `DRAFT`，不自动通知；
7. 模型不可用时任务 `FAILED`，不破坏已有纪要/待办。

### 7.5 数据清理（只允许清理自己创建的测试数据）

1. 确认测试会议 ID / 待办 ID / 纪要 ID；
2. 先删子表：`todo_item`、`meeting_minutes`、`meeting_participant`、`ai_*`；
3. 再删 `meeting`；
4. 不要使用 `DELETE FROM meeting` 全表清空；不要碰会议 1/2/4/5/10/11/12，除非用户明确要求。

## 8. 测试结论

- **已验证**：数据库结构、构建产物、会议 11 自动结束时间、AI 任务成功落库、AI 待办草稿状态、当前数据的一致性；2026-11-14 17:12 健康检查、四页页面和新建会议弹窗回归。
- **历史手工验证但未回归**：会议权限/地点、手动纪要、摘要 AI、待办派发/改派/批量、站内信。
- **未验证**：AI 模型不可用降级、并发、性能、真实多人会议准确率。
- **未实现/未测**：Controller/Mapper/数据库层自动化测试（当前只覆盖 6 个核心类）、AI 流水线、Git 追溯、部门级数据范围（当前只按本人相关收窄）、上传接口权限。
- **当前阻塞**：无；8080 已启动。服务为本地进程，终端/机器重启后需要重新启动。

> 任何后续 Agent 修改代码后，至少补做第 7.1 节；涉及对应模块时补做 7.2–7.4。测试结果更新到本文件，不要只写在聊天记录里。
