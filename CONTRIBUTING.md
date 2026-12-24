# 贡献指南 / Contributing

感谢你对 **会议智记（Meeting AI）** 的关注！

## 开发流程

1. Fork 本仓库并从 `main` 切出新分支（例如 `feat/xxx`、`fix/xxx`、`docs/xxx`）。
2. 保持改动聚焦：一个提交只做一件事，避免将格式化、文档重写与业务改动混在同一提交。
3. 提交信息遵循 [Conventional Commits](https://www.conventionalcommits.org/) 格式：
   - `feat:` 新功能
   - `fix:` Bug 修复
   - `docs:` 文档更新
   - `refactor:` 重构（不改变外部行为）
   - `test:` 新增或修改测试
   - `security:` 安全加固或脱敏
   - `chore:` 构建、依赖或仓库维护
   - `ci:` CI/CD 与自动化配置

## 提交前检查清单

- [ ] **不含敏感信息或大文件**：不要提交 `.env`、`backend/application-local.yml`、`api/`、真实录音、模型权重或本机绝对路径。
- [ ] **后端测试通过**：
  ```bash
  cd backend && mvn -B test -Dtest='!*IntegrationTest,!*ServerTest'
  ```
- [ ] **前端类型检查与构建通过**：
  ```bash
  cd frontend && npm run typecheck && npm run build
  ```
- [ ] **文档同步**：若改动了接口、表结构、启动参数或目录结构，请同步更新 `README.md`、`README.en.md` 或 `docs/` 下对应文档。
- [ ] **注意**：前端 `npm run build` 会输出静态资源到 `backend/src/main/resources/static/`，请确认变更符合预期。

## 问题反馈与安全漏洞

- 功能建议与 Bug 反馈请使用 `.github/ISSUE_TEMPLATE/` 中提供的模板。
- 安全相关问题请勿公开披露细节，参阅 [SECURITY.md](SECURITY.md)。
