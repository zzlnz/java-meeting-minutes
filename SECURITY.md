# 安全策略 / Security Policy

## 支持版本 / Supported Versions

当前项目处于 `v0.1.0` 演示与开源初始阶段，仅对 `main` 分支最新代码提供安全修复。

## 适用边界说明（重要） / Deployment Scope Warning

本项目定位为 **本地 / 内网演示与学习项目**，请注意以下已知的演示级设计，**切勿直接暴露到公网生产环境**：

- **会话与鉴权**：`LoginInterceptor` 在无 `HttpSession` 时支持通过请求参数（`operatorId` / `userId` 等）或 `X-Operator-Id` 请求头传递身份，以方便本地演示与接口调试；`AuthController` 下发的演示 Cookie 未开启 `Secure` 与 `SameSite` 属性。
- **默认演示密码**：`db/seed.sql` / `db/demo_dataset.sql` 中的演示账号以及新增员工未填写密码时使用默认演示口令 `123456`（仅用于本地演示）。
- **本地模型配置**：通过前端保存的云端 LLM 配置默认写入 `~/.meeting-ai/llm-config.json`（POSIX 权限 `600`），接口响应仅返回掩码，不回传明文 Key。

如计划部署到多用户或公网环境，请务必先重构为严格的服务器端鉴权（如 Spring Security + JWT/HTTPS Cookie）、强制强口令策略、收紧文件上传/访问范围并配置 TLS。

## 隐私与密钥使用准则 / Secrets & Privacy Guidelines

- 切勿提交 `.env`、`backend/application-local.yml`、`db/create_user.local.sql`、`api/`、`*.pem`、`*.key` 或任何云服务密钥文件。
- 切勿上传或提交真实会议录音、转写原文、参会人真实联系方式或本地数据库文件。
- 本仓库已启用 `.gitignore` 拦截规则与 GitHub Actions Gitleaks 密钥扫描；若不慎在本地或远端泄露密钥，请**立即轮换/吊销旧密钥**，再清理 Git 历史。

## 漏洞反馈 / Reporting a Vulnerability

如发现安全问题，请**不要**在公开 Issue 中直接贴出密钥、利用载荷或敏感数据。请通过以下方式私下反馈：

- 在 GitHub 仓库的 **Security → Advisories → Report a vulnerability** 中私密提交（如已开启）；或
- 提交不包含敏感细节的 Issue 请求私密联系方式，维护者将在合理时间内跟进。
