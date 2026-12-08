# 技术决策（DECISIONS）

> 快照日期：**2026-12-07**
> 数字口径见 [FACTS.md](FACTS.md)；文档同步规则见 [DOC_SYNC.md](DOC_SYNC.md)。
> 记录目的：避免后续 Agent 重复尝试已失败方案，或误把“现状”当成“最佳实践”。
> 标注“现状”的条目不是推荐方案；标注“待确认”的条目没有足够代码/文档证据，不能替项目下结论。

## 1. 技术选型

### D-001 后端：Spring Boot 3.3.5 + Java 17 + MyBatis-Plus 3.5.7

- 状态：已采用，当前有效。
- 依据：`backend/pom.xml`、`application.yml`。
- 理由（来自现有 README/代码结构）：课程要求 JavaEE/SSM 业务底座；Spring Boot 提供 Web、Validation、异步、定时；MyBatis-Plus 提供分页和 CRUD，减少样板代码。
- 影响：所有 Controller 返回 `Result`，Service 用 `Wrappers` 拼查询；分页依赖 `MybatisPlusConfig`，移除插件会导致 `selectPage` 失效（一次查全表）。
- 不要做：不要为了“现代化”擅自替换为 JPA/WebFlux/Spring Security 全栈；这会重写鉴权、分页和大量 DTO。

### D-002 前端：原生 HTML/CSS/JavaScript 单页

- 状态：已采用，当前有效。
- 依据：`backend/src/main/resources/static/index.html`、`demo.html`、`app.html`、`app.js`、`app.css`；`pom.xml` 无前端插件。
- 理由（现有 README 写明）：无构建、无 CDN、局域网可离线演示；课程答辩环境不需要 Node 构建链。
- 代价：`app.js` 约 4569 行、全局 `state`、手写事件委托；大改时容易耦合。可以拆模块，但不要在没有构建工具的情况下引入 JSX/TypeScript。
- 不要做：不要引入 Vue/React/Element Plus 后只改一半；当前没有构建配置，混用会直接导致页面打不开。

### D-003 AI 只产草稿，人工确认后才写业务状态

- 状态：已采用，核心不变量。
- 依据：`AiTaskRunner` 调 `MinutesService.saveAiDraft` / `TodoService.createAiTodos`；AI 待办 `source=AI`、`need_review=1`、`dispatch_status=DRAFT`；`TodoService.dispatch` 是通知负责人的唯一入口。
- 理由：AI 抽取存在人名/日期错误；课程答辩需要展示“AI 不替代人做决定”的边界。现有小样本评测也证明人名和日期需要规则兜底（`docs/AI评测报告.md`）。
- 影响：AI 生成后会议进入 `MINUTES_PENDING`，纪要仍是草稿；待办不会自动通知。用户必须点发布/确认派发。
- 不要做：不要让 AI 直接 `PUBLISHED` 或直接 `DISPATCHED`；不要把“AI 生成成功”等同于“业务已完成”。

### D-004 待办拆成 `dispatch_status` 与 `status` 两个维度

- 状态：已采用，替代旧的单一状态方案。
- 依据：`todo_item.dispatch_status`（`DRAFT/DISPATCHED`）、`status`（`PENDING/ACCEPTED/DOING/DONE/OVERDUE/CANCELLED`）；`db/migration_dispatch.sql`；`docs/待办派发工作流.md`。
- 理由：旧方案把“待确认/待接收/派发/接单”挤在一个 `status` 与 `need_review` 上，同一行出现多个按钮，用户分不清“AI 草稿还没人确认”与“已派给王五、等王五接单”。
- 影响：派发只允许 `DRAFT`；重复派发返回 409；改派只允许 `DISPATCHED`；逾期扫描只扫 `DISPATCHED`。
- 已放弃方案：单一 `status` + `need_review` 混合表达；已由 `migration_dispatch.sql` 迁移。
- 注意：`docs/待办派发工作流.md` 有一句“CANCELLED 允许 ADMIN/MANAGER”，与代码不符；代码只允许 ADMIN/创建人/派发人/负责人取消。

### D-005 模型只输出原文时间短语，日期由 Java `DateResolver` 换算

- 状态：已采用。
- 依据：`PromptTemplates.extractSystem` 要求 `dueText` 只抄原文；`MinutesPipeline.normalize` 调 `DateResolver`；`MinutesSummaryAiService` 同样使用 `DateResolver`。
- 理由：`docs/基线报告.md` 记录模型把“下周一/二/三”全部算成 `+1 天`，日期准确率 0/4；改由代码换算后 4/4。
- 影响：模型不输出具体日期；代码以会议 `startTime` 为基准（为空回退 `now`），默认 18:00；支持今天/明天/后天/本周X/下周X/下下周X/X月X日/月底等。
- 不要做：不要让模型直接输出 `dueTime` 并落库；不要在没有基准时间的情况下猜日期。

### D-006 负责人必须来自参会人白名单，并有原文依据

- 状态：已采用。
- 依据：`AssigneeResolver`；`PromptTemplates.extractSystem` 的白名单规则；`MinutesPipeline.normalize` 的 `confidence` 计算。
- 理由：基线中原文只说“我这边”，模型却输出“陈志强”；必须防止跨会议/跨句臆造。
- 规则：白名单 = 会议组织者 + 参会人；quote 含姓名直接采信；quote 不含但全文出现 → 采信但标记复核；全文没有 → 置空；模型没给姓名时，才用 25 字上下文 + “姓名+标点”兜底。
- 影响：置空后待办显示“待指派”，必须人工补；AI 不会瞎派。
- 不要做：不要把“模型给了名字”当成事实；不要扩大上下文窗口到整段（曾因 80 字窗口误判，收紧到 25 字）。

### D-007 结束时间自动记录，编辑表单不覆盖

- 状态：已采用。
- 依据：`MeetingService.create` 强制 `endTime=null`；`MeetingService.update` 忽略结束时间；`changeStatus` 在 `ONGOING → FINISHED` 写 `LocalDateTime.now()`。
- 理由：用户明确要求“结束时间按点击结束会议的实际时间，减少手填”；现实中结束时间也不该由人事先猜。
- 影响：新建表单不显示结束时间，只显示提示；`MeetingForm.endTime` 保留为历史兼容字段，但传了也不会生效；已发布会议不可改。
- 已知边界：旧数据会议 4/5 的 `end_time=NULL` 是旧逻辑没记录，不能凭推测补。

### D-008 新建/编辑会议复用同一个弹窗和同一套字段

- 状态：已采用。
- 依据：`app.js openMeetingModal(meeting = null)`；详情「编辑信息」仅在 `canEditMeeting(m)` 显示。
- 理由：避免出现“创建弹窗”和“编辑弹窗”两套 HTML/校验，字段一改就漏；用户明确要求不能做成重复两套。
- 影响：编辑时隐藏结束时间字段；提交 `PUT`；新建提交 `POST`；标题/部门/开始时间/地点/参会人共用。
- 不要做：不要为“编辑”单独复制一份弹窗代码。

### D-009 摘要上限统一 2000 字

- 状态：已采用；**2026-11-14 后已统一**。
- 依据：`MinutesService.MAX_SUMMARY_LENGTH=2000`、`MinutesSummaryAiService.MAX_SUMMARY_LENGTH=2000`、`MinutesPipeline.MAX_SUMMARY_LENGTH=2000`、前端 `maxlength="2000"`。
- 理由：数据库 `summary TEXT`，但产品要求“摘要不要无限长”；2000 字足够覆盖一场短会，也能让前端计数可控。
- 影响：手动保存、AI 识别、AI 流水线归一化都会在 2000 字处截断/拒绝；前端有 `0/2000` 计数。
- 历史：早期 AI 流水线曾截 300 字，与手动 2000 字不一致；该差异已修复，**不要再按“300 字”实现或描述**。

### D-010 `topics/decisions` 用 LONGTEXT 存 JSON 字符串，不用 MySQL JSON 类型

- 状态：已采用。
- 依据：`meeting_minutes.topics/decisions` 为 `LONGTEXT`；`MinutesService.normalizeArray` 用 Jackson 清洗后写字符串；前端 `parseList` 解析。
- 理由（现有 README）：兼容旧数据，AI 流水线与旧接口无需改表；MyBatis-Plus 映射简单。
- 代价：不能直接用 SQL 查询 JSON 内部字段；统计/筛选要应用层解析；格式错误只能靠 Service 校验。
- 不要做：不要在不迁移数据的情况下直接把列改成 `JSON`；MySQL 8.4 虽支持 JSON，但旧数据/驱动/兼容性需单独验证。

### D-011 通知幂等：`user_id + type + biz_id` 只发一次

- 状态：已采用。
- 依据：`NotifyService.send` 先 `selectCount` 再插入。
- 理由：避免重复派发/重复发布刷屏；同一业务对象对同一用户的同类通知只保留一条。
- 代价：同一任务改派回原负责人、或需要再次提醒时，不会重复发；如果产品要求“每次操作都通知”，需要改幂等键或加事件序号。
- 不要做：不要在没有评估的情况下删掉幂等判断；会制造重复消息。

### D-012 数据库不使用外键，靠应用逻辑维护关联

- 状态：现状（原因未在代码/文档中明确记录，待确认）。
- 依据：`db/schema.sql` 无 `FOREIGN KEY`；关系只在实体字段和 Service 中体现。
- 影响：删除会议/纪要/待办时没有数据库级联；`reset_demo.sql` 用 `SET FOREIGN_KEY_CHECKS=0` + 手动顺序清理。若新增关联表，必须自己维护清理顺序。
- 不要做：不要假设数据库会帮你级联删除；不要直接 `DELETE meeting` 而留下参会人/纪要/待办孤儿数据。
- 待确认：是否要补外键，需评估现有数据质量和演示脚本。

### D-013 登录：BCrypt + 演示级 Session/Cookie + 拦截器，仍不引入完整 Spring Security

- 状态：现状（课程演示级），不是生产方案。
- 依据：`pom.xml` 只有 `spring-security-crypto`；`AuthService` 校验账号 + BCrypt；`AuthController` 写 HttpSession（8 小时）与 HttpOnly Cookie；`LoginInterceptor` 拦截写请求，校验身份存在且 `status != 0`；前端仍以 `localStorage.meetingUser` 为主。
- 理由：课程需要演示 Session/Cookie/Filter/Interceptor 等 JavaEE 组件，同时不引入整套 Security 的配置成本；答辩重点在业务和 AI。
- 风险：身份仍可伪造（Session 优先，但 query 参数 `operatorId/userId/creatorId` 也接受）；没有 CSRF、权限模型、统一角色校验；`/api/search`、`/api/statistics` 无数据范围过滤。已补接口级校验：会议编辑/删除/状态、纪要编辑/发布、待办派发/改派/执行、文件上传/删除/解析、用户/部门写操作。
- 不要做：不要把当前权限描述为“已实现认证授权”；不要在文档/答辩中写“生产可用”。
- 后续若要改：用 Spring Security + JWT/Session 替换 `LoginInterceptor` 的身份解析，再逐个接口补角色与数据范围；这是跨模块改造，不能只改前端。

### D-014 无 Redis / 消息队列 / 向量库 / RAG

- 状态：已采用（课程演示范围）。
- 依据：`pom.xml` 无相关依赖；源码无 Redis/MQ/向量库；AI 用 `@Async` 线程池 + `ai_task` 轮询。
- 理由：本地单机演示，减少外部依赖；长会议用“切块 + 归并”，不做检索增强。
- 代价：并发任务受线程池限制（核心 2、最大 4、队列 20）；同一会议同时只能有一个运行中任务；模型调用失败只能重试，没有缓存。
- 不要做：不要为了“架构先进”引入 Kafka/Redis/Chroma 而没有实际演示需求；会拉长启动链。

### D-015 上传限制与文件类型

- 状态：已采用。
- 依据：`spring.servlet.multipart.max-file-size: 200MB`；`MeetingService.EXT_WHITE_LIST = mp3/m4a/wav/aac/amr/txt`。
- 理由：会议录音可能较大；txt 直接作为文字稿，避免无 ASR 环境时无法演示。
- 影响：txt 上传会直接写 `meeting.transcript` 且 `transcript_source=MANUAL`；音频上传只存路径，转写在 AI 任务里做。
- 不要做：不要放开任意扩展名；不要把用户文件名直接拼到磁盘路径（现有代码用 UUID + 扩展名，并校验 `target.startsWith(dir)`）。

### D-016 AI 任务异步状态机 + 前端轮询

- 状态：已采用。
- 依据：`AiTaskRunner` 的 `@Async("aiExecutor")`；`ai_task.status/progress`；`app.js pollTask` 每 2 秒。
- 理由：whisper + LLM 可能几十秒到几分钟，不能阻塞 HTTP 线程；状态落库便于刷新页面后继续看进度/失败原因。
- 代价：没有 SSE，轮询有 2 秒延迟；页面关闭后任务仍在后台跑；任务失败只写 `error_msg`。
- 不要做：不要在 Controller 里同步跑完整条 AI 链路；会拖死 Web 线程。

### D-017 摘要 AI 识别不落库

- 状态：已采用。
- 依据：`MinutesSummaryAiService.extract` 只返回 DTO；`MinutesController.extract` 不调保存；前端只填表单。
- 理由：用户手动写摘要后，AI 只是“加速填表”，最终内容必须由用户核对；避免 AI 结果直接覆盖/落库。
- 影响：每次点按钮都会重新调用模型；结果不持久，关闭弹窗即丢失；保存仍走 `MinutesService.create/update`。
- 不要做：不要在 `/ai/extract` 内部写 `meeting_minutes`；这会绕过人工确认。

### D-018 手动待办重存时只清理同版本 `MANUAL+DRAFT`

- 状态：已采用。
- 依据：`TodoService.deleteManualDrafts(minutesId)` 只删 `source=MANUAL`、`dispatch_status=DRAFT` 的同 `minutesId` 记录；`syncManualTodos` 在保存/更新时调用。
- 理由：用户反复编辑纪要时，未派发的手动待办应跟随表单更新；已派发/已完成的任务不能被覆盖，否则会丢执行状态和通知。
- 影响：已派发的手动待办不会随纪要编辑删除；如果用户要改已派发任务，应走改派/取消，不是重存纪要。
- 不要做：不要把所有同 `minutesId` 的待办都删掉重插；会破坏已派发任务。

### D-037 ASR 纠错词表外置到配置，且用列表不用 Map

- 状态：已采用，当前有效。
- 依据：`AiProperties.corrections` 是 `List<String>`（元素形如「错词=正词」）；`TranscriptCorrector` 解析后按错词长度降序拼成正则，单遍扫描替换。
- 理由：词表原本硬编码 8 条，与 `docs/AI评测报告.md` 声称覆盖的 15 组实测错字严重不符（实测覆盖率 2/17）。外置后可以由实测脚本驱动补表。另外 Spring 宽松绑定会**静默丢弃含中文的 Map 键**（实测 23 条只绑定到 2 条），列表按下标绑定，值里的中文不受影响。
- 影响：改词表不再需要改代码；`TranscriptCorrectorTest` 里有一条断言专门锁住「绑定后是 23 条且中文键不变」，防止这个坑回归。
- 不要做：不要改回 `Map<String,String>`；不要把词表落到数据库表（要同步表数口径和漂移检查）。

### D-038 分块抽取失败记录缺口，而不是让整个任务失败

- 状态：已采用，当前有效。
- 依据：`AiTaskRunner.runSingle` 的逐块循环加了 try/catch，缺口以 `ChunkGap` 落到 `meeting_minutes.gaps`；全部块失败才抛异常。范式照抄 `runBatch` 已有的 per-item 容错。
- 理由：原来单块失败会让已成功的块全部丢弃，长会议里这等于白跑一遍。
- 影响：新增 `gaps` 列（`db/schema.sql` + `db/migration_gaps.sql` + `SchemaUpgradeInitializer` 幂等补列）；前端纪要里多一块「未处理到的片段」。
- 不要做：不要把块任务提交回 `aiExecutor` 做真并行——父任务已占一个池线程，队列填不满时永远扩不到 max，会饥饿死锁并被 30 分钟超时回收。

### D-039 质量复核做成纯规则，不调模型

- 状态：已采用，当前有效。
- 依据：`MinutesReviewer` 只做三件事：待办与决策的 `quote` 能否在转写里定位、摘要是否只是复述标题、命中则降置信度并标 `needReview`。
- 理由：复核是兜底检查，不该再引入一次超时风险和 token 成本；纯规则可以脱离 Spring 单测。
- 影响：复核只标记不阻断落库（守住 D-003「AI 只产草稿」）；结论写 `ai_artifact` 的 `REVIEW` 阶段。
- 不要做：不要让复核「打回重做」，会引入循环；不要忘记在复核后补一次 `step()` 续期，否则任务会被超时回收。

### D-040 会议类型证据门控：规则先判，模型只能确认或降级

- 状态：已采用，当前有效。
- 依据：`MeetingTypeDetector` 先按词表打分（标题命中权重 3、正文 1），不足 2 分直接降级为 `GENERAL` 且不调模型；够了才让模型复核，模型只能投反对票。
- 理由：类型原本完全由用户选定、无任何校验，选错的后果是整份纪要套了错误的结构。
- 影响：门控改的是内存里的 `Meeting`，**不落库**，所以 `MeetingVO.templateType` 仍是用户选的值，界面看不到门控结果，只能靠 `ai_artifact` 的 `TYPE_GATE` 阶段讲。
- 不要做：不要让模型把通用会议升级成特定类型；不要把门控结果落库而不改 `FACTS.md`。

### D-041 纪要导出用 POI + PDFBox，不用 itext

- 状态：已采用，当前有效。
- 依据：`poi-ooxml 6.0.0`（Word）、`pdfbox 3.0.8`（PDF）；渲染器是无状态的「POJO 进、byte[] 出」，接口是 `GET /api/minutes/{id}/export?format=docx|pdf`。
- 理由：itext 是 AGPL，课程作业答辩被问到不划算；PDFBox 是 Apache 2.0。
- 影响：新增两个重型依赖（POI 约 15–20MB），首次构建要真下载；PDF 必须嵌入含中文字形的 TTF，按「配置项 `minutes.export.pdf-font` 优先 + 常见系统字体兜底」解析，都找不到就抛明确错误。
- 不要做：不要边渲染边写响应——中途异常会被全局异常处理器渲染成 JSON 混进二进制流，文件打不开；不要引入 `.ttc` 字体集合（PDFBox 无法直接加载）。

## 2. 已尝试但放弃 / 已修正

### D-019 模型直接算日期（已放弃）

- 原方案：让模型输出具体 `dueTime`。
- 结果：基线中“下周一/二/三”全部 +1 天，0/4 正确（`docs/基线报告.md`）。
- 替代：模型只输出 `dueText`，`DateResolver` 代码换算。
- 结论：不要回退。

### D-020 单一待办状态混合“派发/执行”（已放弃）

- 原方案：一个 `status` + `need_review` 同时表达所有阶段。
- 问题：同一行出现“待确认/待接收/派发/接单”，用户无法判断下一步；重复派发难拦。
- 替代：`dispatch_status` + `status` 双维度（D-004）。
- 结论：不要合并回单一字段。

### D-021 前端用 `toISOString().slice(0,16)` 生成开始时间（已修正）

- 原方案：`new Date().toISOString().slice(0,16)`，得到 UTC。
- 问题：本地 08:12 被写成 `2026-11-14 00:12`；用户明确反馈“开始时间显示不对”。
- 替代：`localDateTimeValue()` 用 `getFullYear/getMonth/getDate/getHours/getMinutes` 生成本地时间。
- 结论：任何 `datetime-local` 默认值都不要用 `toISOString()` 截断。

### D-022 负责人上下文兜底窗口 80 字（已收紧）

- 原方案：模型没给姓名时，在 quote 前 80 字找“姓名+标点”。
- 问题：把王五的测试待办误判给李四（`docs/AI评测报告.md`）。
- 替代：窗口收紧到 25 字，只在模型没填负责人时启用，且要求姓名后紧跟逗号/顿号/冒号。
- 结论：不要放宽窗口；优先让模型输出 quote，再用规则校验。

### D-023 上传不等于结束，纪要待确认只从 FINISHED 进入

- 背景：`applyTranscript` 与 AI 成功回写会无条件把 `DRAFT/ONGOING` 会议置为 `MINUTES_PENDING`，与“结束时间只由结束会议写入”冲突。
- 决策：上传录音/文字稿只保存素材，不改会议状态；`markMinutesPending` 仅允许 `FINISHED → MINUTES_PENDING`；结束会议时若已有 `DRAFT` 纪要，自动进入 `MINUTES_PENDING`。
- 影响：未结束会议可以先上传、先出纪要草稿，但会议状态不变；发布纪要要求会议已 `FINISHED`（或已发布后新建版本）。
- 放弃方案：上传即视为结束（`end_time` 为空，破坏状态机与演示语义）。

### D-024 会议文件独立建表，启动时幂等自检

- 背景：`meeting` 只有单个 `audio_path/audio_name/audio_size`，无法支持多文件、标签、检索、批量删除。
- 决策：新增 `meeting_file` 表（不改现有字段）；文件状态 `UPLOADED/PARSING/SUCCESS/FAILED`；删除为物理删除（记录 + 磁盘）；标签用逗号分隔字符串，上限 5 个。
- 兼容：上传/解析时同步 `meeting.audio_path/transcript`，既有 AI 生成入口保持可用；`meeting_file.task_no` 关联 `ai_task`，完成后回写状态。
- 部署：`MeetingFileSchemaInitializer` 在启动后执行 `classpath:db/meeting_file.sql`（IF NOT EXISTS），失败只告警，不阻塞启动；同时保留 `db/migration_meeting_file.sql` 供手动执行。
- 限制：标签检索用 `LIKE`，会议文件数量不大时可接受；不做全文检索。

### D-025 异步解析任务在事务提交后触发

- 背景：`FileService.parse` 标注 `@Transactional`，`ai_task` 插入在同一事务中；若此时直接调用 `@Async runner.run`，工作线程会先于事务提交执行，`selectById` 读不到任务而直接返回，任务永久停在 `QUEUED`。
- 决策：`AiTaskService.trigger` 在存在事务同步时注册 `afterCommit` 回调再调用 `runner.run`；无事务时直接调用。
- 影响：文件解析、任务重试、直接创建任务三条路径统一；E2E 实测任务 12.7 秒完成。
- 不要做：不要在事务方法内直接调用 `@Async` 方法并依赖它立即读到未提交数据。

### D-026 网页录音：MediaRecorder + 文件上传 + 转写分句

- 状态：已采用。
- 依据：`app.js startRecording/stopRecording/renderRecBar`；`meeting_file.transcript_segments`；`FileService` 白名单含 `webm/ogg/mp4`。
- 理由：答辩现场不方便准备外部录音设备；浏览器录音可直接进入同一套文件/解析链路。
- 影响：录音中刷新/关闭有 `beforeunload` 提醒；停止后上传为音频文件；会议结束后可一键整理；ASR 分句用于录音与文字稿联动。
- 限制：依赖浏览器 `MediaRecorder` 与麦克风权限；Firefox/Safari 的编码格式不同，已按 `audio/webm|mp4|ogg` 兼容。

### D-027 全局搜索用 JdbcTemplate + LIKE，不引入全文索引

- 状态：已采用（课程演示范围）。
- 依据：`search/SearchService` 用 `JdbcTemplate` 对 `meeting.title`、`meeting_minutes.summary/topics/decisions`、`todo_item.content`、`meeting_file.content` 做 `LIKE`；`/api/search`。
- 理由：数据量小，避免引入 Elasticsearch/全文索引；四类结果足够支撑“搜索 ⌘K”演示。
- 影响：关键词前后模糊匹配；`%/_` 已转义；`limit` 上限 20；无权限/部门过滤。
- 不要做：不要把 LIKE 搜索描述为“全文检索”；数据量大时应换全文索引或搜索引擎。

### D-028 会议统计接口作为 Web 组件演示，不强行做前端页面

- 状态：已采用。
- 依据：`statistics/StatisticsController` 提供 `/api/statistics/meeting-status` 与 `/form`；前端未接入。
- 理由：课程评分需要展示 `@DateTimeFormat`、`@ModelAttribute`、自定义枚举 Converter；业务价值低于主链，避免为演示加一个半成品页面。
- 影响：接口只读、无权限校验；答辩时可用 curl/接口文档演示，不要声称“已有统计页面”。

### D-029 JavaEE Web 组件以“可运行示例”方式保留

- 状态：已采用。
- 依据：`common/web/`（`@WebServlet`、`Filter`、`Interceptor`、`Listener`、redirect/forward）、`common/aop/ServiceTimingAspect`、`MeetingStatusConverter`、`GlobalBindingConfig`。
- 理由：课程评分包含 Web 组件、SpringMVC 数据绑定/页面跳转、AOP；这些示例不影响主链，但能让评分点“可见、可测”。
- 影响：`@ServletComponentScan` 已开启；`/legacy/ping` 不经过 Spring MVC；`X-Trace-Id` 写入响应头；AOP 只记日志。
- 不要做：不要把示例组件接到主链关键路径上；不要为了“架构纯净”删掉它们（会影响答辩得分点）。

### D-030 会议模板类型影响 AI Prompt，不改变业务状态机

- 状态：已采用。
- 依据：`meeting.template_type`（`GENERAL/REVIEW/WEEKLY/ONE_ON_ONE/RETRO`）；`PromptTemplates.templateInstruction`。
- 理由：不同会议类型的议题/决策/待办侧重点不同；模板只影响抽取提示，不影响状态流转。
- 影响：前端新建会议可选模板；AI 抽取时拼入对应指令；手动纪要不受限制。

### D-031 集成测试使用真实 MySQL + 类级事务回滚

- 状态：已采用。
- 依据：`FullChainIntegrationTest`、`WebComponentsServerTest`；`@SpringBootTest` + `@Transactional`；`@MockBean` 替换 `AiTaskScheduler`/`TodoScheduler`。
- 理由：单元测试用 Mockito 隔离依赖，覆盖不到 Filter → Interceptor → Controller → Service → Mapper → MySQL 的跨层协作；真实库能验证唯一索引、条件更新、事务回滚。
- 影响：`mvn test` 需要本地 `meeting_ai` 与 `application-local.yml`；测试类级回滚，但批量原子性用例用 `Propagation.NOT_SUPPORTED` 观察真实回滚，finally 需清理自提交数据。
- 不要做：不要在集成测试里触发真实 ASR/LLM；两个 Scheduler 必须 mock，避免污染演示库。

### D-032 文档以 FACTS + DOC_SYNC + 检查脚本防止漂移

- 状态：已采用（2026-12-03）。
- 依据：`docs/ai-context/FACTS.md`、`DOC_SYNC.md`、`check-doc-drift.sh`。
- 理由：项目多次出现“代码已更新、文档仍写旧数字/旧结论”的问题（测试数、表数、摘要长度、Session、类名）。
- 影响：结构变化先改 FACTS，再改叙述文档；任务收尾必须跑检查脚本并 PASS。
- 不要做：不要手改一个数字了事；不要让检查脚本长期 FAIL。

### D-033 LLM 双后端：默认本地 Ollama，可运行时切任意 OpenAI 兼容云端

- 状态：已采用（2026-12-05，`cc9d57e` + `459833b`）。
- 依据：`ai/llm/LlmClient`（接口）、`OllamaLlmClient`、`OpenAiCompatLlmClient`、`RuntimeLlmClient`（按配置版本号选实现）、`ai/service/AiLlmSettingsService`、`ai/controller/AiSettingsController`、`AiStatusController`；执行与回归记录见 `docs/工作流优化计划.md` §9（2026-12-05，含用本地 OpenAI 兼容桩服务的云端回归）。
- 理由：本地 `qwen3.5:9b` 保证答辩现场离线可用；同时需要一个不受单机显存限制的备选，且必须是**通用 OpenAI 兼容协议**而不是绑定某家 SDK，换供应商只改地址和模型名。
- 影响：
  - 上层流水线仍只依赖 `LlmClient`，`MinutesPipeline` 等不需要知道后端是谁；新增的是 2 个控制器、4 个方法级映射、10 个主源码文件。
  - 配置双份保存在本机 `~/.meeting-ai/llm-config.json`（POSIX 下 600），保存后 `version` 递增，`RuntimeLlmClient` 自动重建底层客户端，**不需要重启应用**。
  - `application.yml` 的 `ai.llm.*` 仍是启动默认值，本机配置文件优先。
  - API Key 只写不读：接口只返回 `apiKeyMasked` / `apiKeyConfigured`；`clearApiKey=true` 才清空。
  - 只有 `ADMIN` 能改（`assertAdmin`），连通性测试用表单里未保存的配置真实发一次请求，失败也返回 `code=0` 由前端提示。
- 不要做：不要把 Key 回显给前端或写进日志/文档；不要为此引入 Spring AI / 各家 SDK 依赖；不要把默认 provider 改成 `cloud`（离线答辩会挂）；不要在集成测试里打真实云端端点。
- 当前验证缺口：见 [TESTING.md](TESTING.md) §6——设置与切换链路没有专属自动化用例。

### D-034 答辩前不做结构性重构，先建立可讲述性

- 状态：已采用（2026-12-07）。
- 依据：本次对话结论；39 个提交 / 单一作者 / 3 周内产出 125 个主源码文件 + 4512 行 `app.js`，属于 AI 批量产出、人做验收的节奏，作者本人无法复述主链。
- 理由：课程评分主体是 SSM 综合案例（40 分）与口头问答，"讲不出自己的系统"比"架构不够优"扣分更重；在缺少心智模型时重构，等于往不理解的系统里再叠一层不理解的代码。
- 影响：
  - 重构推迟到"能端到端复述主链"之后，且只做**单点**，不做全局改造。
  - §4 待确认决策里的"补外键""前端模块化""搜索数据范围"继续保持待确认，不因本次讨论而视为已决定。
  - 单点候选按评分表性价比排序：数据关系显式化（MyBatis 栏要求完整 E-R 图，而当前 13 表 0 外键）> 权限判定集中化（Web 组件栏要求参与者/用例清晰）> 前端拆模块（对得分帮助最小）。
  - 理解冲刺的切入方式已定：纵切**手动业务主链**（建会 → 6 态流转 → 手写纪要 → 发布只读 → 待办派发 → 执行）。
- 不要做：不要在建立可讲述性之前改 `app.js` 的**模块划分与分包结构**、改数据模型；不要把"重构"当成整理代码风格的手段。
- 与 [ADR-0001](../adr/0001-放弃纸感公文视觉隐喻.md) 的关系：那条（2026-12-07，另一会话拍板）是**视觉层**决策，要重写 `docHead/docSection/docFoot/stamp` 与 `app.css` 的纸感样式，属"换表现"，不属本条禁止的"换结构"。两者不冲突，但**实施顺序应由可讲述性决定**：先能复述主链，再动视觉，否则改完更讲不出来。

### D-035 历史测试文档与脚本物理出仓，仓内不留 `docs/testing/`

- 状态：已采用（2026-12-07）。
- 依据：本次对话结论；目标是"防止后续 AI 读到过期口径误判现状"。
- 理由：`docs/testing/` 承载大量定格在某天的旧口径（`105/105`、`118/118`、旧静态版本号、旧机器用户主目录下的绝对路径），而这些文件已被 Git 追踪，任何全仓搜索都会命中。就地标注或移入 `docs/archive/` 都拦不住检索命中，只有移出仓库目录才真正不再进入 agent 的视野。
- 备选方案（已否决）：就地加横幅（拦不住 grep）、建 `docs/archive/`（同样可被搜到）、直接删除（历史证据不可再生）。
- 影响：
  - 迁移位置：仓库同级 `../JAVA会议纪要-归档/`，保留原相对结构以便整体回迁。
  - 移出范围：`docs/testing/` 全部（4 份 md + 29 evidence + 15 screenshots + 7 scripts，55 个追踪文件），加本地 gitignored 的 `.trae/`、`.workbuddy-ai/`、3 个 `.DS_Store`。
  - **测试脚本随之失效**：4 个脚本用 `../../..` 定位仓库根（`perf_test.sh:6`、`api_test.py:23`、`ui_test.js:12`、`frontend_bugfix_check.js:12`），出仓后根路径解析到桌面目录。仓库不再承诺可复现那 114 项接口 / 14 项 Web 组件 / 22 项 UI 验证。
  - 仓内保留 3 行指针 `docs/testing/README.md`，只说明去向和现行口径入口，**不含任何历史数字**。
  - 现行测试口径唯一来源是 [TESTING.md](TESTING.md)；`evidence/` 出仓后，历史结论的证据位置记录在指针文件里，不再在正文中散落相对路径。
  - 答辩材料原有的两条 `../docs/testing/*.md` 引用随目录整体出仓而悬空（见 D-036）；`../答辩材料/` 已不属本仓库维护范围，如需用它答辩，届时单独修链接。
- 不要做：不要在仓内重建 `docs/testing/` 或复制旧报告回来；不要把出仓误当成"这些结论作废"——它们仍是当时实测值。

### D-036 答辩材料整体出仓，解除“当前处于答辩前冻结期”的状态判定

- 状态：已采用（2026-12-07）。
- 依据：用户已将 `答辩材料/`（25 个追踪文件）与 `会议智记-答辩演示HTML源文件/`（20 个）移至仓库同级目录，并明确“不希望 AI 被之前的文件限制”；答辩日按已知信息不早于 2026-12-21（**待最终确认**），即尚未进入 D-7。
- 理由：这两个目录装的是**交付件**而不是项目事实。它们留在仓库里，会让后续 Agent 读出“改代码必须同步改报告/说明书”“当前不得改主链”这类约束，与项目要继续开发冲突；而真正的评分依据（得分点、报告数字）本就该在提交前一次性对齐，不需要每次改动都跟着动。
- 影响：
  - 仓内不再包含答辩件；目录树条目删除，文字引用统一改成仓库同级 `../答辩材料/`、`../会议智记-答辩演示HTML源文件/`。
  - `docs/team/01-团队协作规范.md` §4.3 的三级冻结表**保留为预案**：未在该节标注答辩日 D 之前不生效；RACI、评审、DoR/DoD 照常执行。
  - 答辩件里定格的代码规模与测试数字（各自记录当天的实测值）不再由本仓库负责同步，提交答辩材料前单独核对。
  - Git 历史仍包含这两个目录（`baseline-2026-12-05`、`c8cbcc8` 等）。要彻底抹除需改写历史，本项目不做。
- 不要做：不要把答辩件复制回仓库；不要在仓内文档写单机绝对路径（检查脚本第 4 项会 FAIL），一律用 `../` 表示仓库同级。

## 3. 已知限制（不属于“决策”，但不能忘）

| 限制 | 事实 | 影响 |
|---|---|---|
| Git 历史起点 | 仓库于 2026-11-14 初始化，之前没有提交记录 | 无法追溯基线之前“为什么改”；后续改动可按提交审查 |
| 测试覆盖边界 | 15 类/120 用例；Service、Controller、集成链路覆盖较好；AI 引擎设置与云端切换仍无专属用例，纯 Mapper SQL 与前端交互仍靠脚本/手工 | 复杂 SQL、浏览器兼容、设置切换仍需人工回归 |
| 权限演示级 | `LoginInterceptor` 只校验身份存在；身份参数可伪造；搜索/统计无范围过滤 | 不能作为生产系统；答辩需说明边界 |
| AI 草稿创建人固定 1 | `saveAiDraft` 传 `1L` | 非管理员组织者的纪要所有者语义不准 |
| AI 待办可无负责人 | Prompt 允许 `assignee=""`；前端保存要求非空行有负责人 | 用户需手动指派后才能保存 |
| 无说话人分离 | 未引入 diarization | 多人会议无法区分“谁说的” |
| 无结果缓存 | `transcript_hash` 字段预留，代码未使用 | 同会议重复生成会重复调用模型 |
| 无 SSE | 前端 2 秒轮询 | 进度有延迟；页面关闭后无法实时通知 |
| 搜索无数据范围 | `/api/search` 不做用户/部门过滤 | 任意访问者（GET 不经过登录拦截）可搜全库 |
| 无部门数据范围 | 待办默认全量分页 | 普通员工“全部”页签可能看到全局数据 |
| `endTime` 历史字段 | DTO 仍保留，但创建/更新不生效 | 外部调用易误解；不要把它当可用字段 |
| 统计无前端 | 仅 `/api/statistics/**` | 不要声称“已有统计页面” |
| 集成测试依赖 MySQL | `FullChainIntegrationTest` | CI/换机需先准备数据库 |
| 测试脚本已出仓 | 见 D-035：`docs/testing/` 的 md、evidence、scripts 全部移至 `../JAVA会议纪要-归档/` | 仓内无法直接重跑接口/Web 组件/UI/性能验证；需要时先从归档取回并按新位置改脚本的 `ROOT` |
| 答辩件不在仓库 | 见 D-036：`../答辩材料/`、`../会议智记-答辩演示HTML源文件/` 在仓库同级，仅存于本机 | 换机不带则丢失；报告里的数字与代码不再自动对齐，提交前需人工核对 |
| 前端单文件 | `app.js` 约 4569 行 | 大改易耦合；拆分需评估答辩风险 |

## 4. 待确认决策（没有足够证据，不能替项目拍板）

1. **数据库是否补外键**：当前无外键；补外键会影响 `reset_demo.sql` 和现有数据清理顺序，需评估。
2. **`TodoService.dispatch` 的确认人语义**：代码 403 文案仍写“会议组织者或管理员”，实际按 `creatorId`/ADMIN 判断。要改成会议组织者，还是保持创建人？需产品确认；文档已按现状统一为“待办创建人/ADMIN”。
3. **前端模块化**：是否拆 `app.js`；当前无构建链，拆分会增加演示环境复杂度，暂不建议在答辩前大改。
4. **统计页面**：是否给 `/api/statistics/**` 补前端页面；当前只作为 Web 组件演示。
5. **搜索范围**：是否为 `/api/search` 补“本人/本部门/下级部门”过滤；当前全库可搜。

已不再待确认（已决定）：

- **AI 摘要长度**：已统一 2000 字，见 D-009。
- **Git 初始化**：已执行 `git init -b main`，历史从基线开始，不能补造之前提交。
- **`applyTranscript` 状态语义**：上传不等于结束，必须点「结束会议」，见 D-023。
- **演示数据**：已统一为根目录 5 个真实文件对应的 5 场会议，见 `db/demo_dataset.sql`。

## 5. 维护规则

- 新增/修改技术方案时，先在本文件加一条 D-0xx，再改代码。
- 推翻旧决策时，不要删除旧条目；把状态改为“已废弃”，写清替代方案和原因。
- 不要记录密码、Token、API Key、数据库连接密码；需要记录配置时只写键名和非敏感值。
- 不确定的“原因”标“待确认”，不要把推断写成事实。
