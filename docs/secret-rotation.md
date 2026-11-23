# Secret Rotation / 机密轮换

**English** | [简体中文](#简体中文)

Operational template for rotating every secret DockYard manages. Treat any
secret that ever appeared in a config file, chat message, or screenshot as
compromised and rotate it — especially before open-sourcing or sharing a
repository that once contained real values.

---

## English

### Inventory

| Secret | Where it lives | Blast radius when rotated |
|---|---|---|
| `JWT_SECRET` | server env / `.env` | all console sessions and machine API tokens are forced to re-login |
| `DOCKYARD_DATASOURCE_PASSWORD` | server env + MySQL account | server restart required |
| `MYSQL_ROOT_PASSWORD` | MySQL container env | only compose administration |
| Credential master key (`DOCKYARD_JENKINS_CRED_KEY` or `dockyard.jenkins.cred-key`) | server env; auto-generated fallback persisted at `~/.dockyard/cred.key` | **all stored SSH/git credentials must be re-saved** (re-encrypted) |
| Fallback admin (`DOCKYARD_JENKINS_LOGIN_*`) | server env | config-account login only; disable it once DB users exist |
| SSH credentials of build/target machines | DB (AES-encrypted) | nothing else; re-test connectivity |
| Git access tokens (clone URLs) | DB / stored URLs | nothing else |
| Webhook tokens | DB (`t_deploy_service.webhook_token`) | update the webhook secret in GitHub/Gitea/GitLab |
| API tokens (`dy_`) | DB | the matching machines lose access until re-created |

### Rotation steps (generic)

1. Generate a fresh value (`openssl rand -base64 48` for keys, strong
   passwords otherwise).
2. Update the secret at its origin (DB row, provider console, `.env`).
3. Update `JWT_SECRET` / env vars on the server and restart:
   `docker compose up -d` (compose) or restart the JVM process.
4. **When rotating the credential master key, also delete `~/.dockyard/cred.key`
   on every server instance** — a stale auto-generated key must never be
   reused silently. Then re-enter every stored credential from the UI
   (they are re-encrypted with the new key).
5. Verify: login works, a smoke deploy succeeds, monitoring collects.
6. Re-test one SSH connectivity and one webhook delivery after rotating
   those categories.
7. **Purge the old value everywhere**: shell histories, `.env` files, CI
   variables, log files, container images, and git history (rewrite or
   fresh repo).

### Weak-default guard

The startup self-check (`InsecureDefaultsChecker`) fails fast when `JWT_SECRET`
or the fallback admin password matches a known leaked default. For a one-off
local run only, pass `-Ddockyard.jenkins.insecure-defaults-allowed=true` to
start anyway — never set this flag in production.

### Suspected-leak response

1. Rotate `JWT_SECRET` immediately — every issued token dies at once.
2. Rotate DB passwords and the credential master key; re-save every stored
   credential (re-encryption with the new key).
3. Rotate SSH keys/passwords of managed machines from the machines' side.
4. Review audit records for logins/tasks outside expected windows.

---

## 简体中文

### 轮换清单

| 机密 | 存放位置 | 轮换影响面 |
|---|---|---|
| `JWT_SECRET` | server 环境变量 / `.env` | 所有控制台会话与机器 API Token 立即失效，需重新登录 |
| `DOCKYARD_DATASOURCE_PASSWORD` | server 环境变量 + MySQL 账号 | 需重启 server |
| `MYSQL_ROOT_PASSWORD` | MySQL 容器环境变量 | 仅影响 compose 管理操作 |
| 凭据主密钥（`DOCKYARD_JENKINS_CRED_KEY` 或 `dockyard.jenkins.cred-key`） | server 环境变量；自动生成的回退密钥持久化在 `~/.dockyard/cred.key` | **全部已存 SSH/git 凭据需重新保存**（重新加密） |
| 兜底超管（`DOCKYARD_JENKINS_LOGIN_*`） | server 环境变量 | 仅影响配置账号登录；DB 用户建立后应禁用 |
| 构建/目标机 SSH 凭据 | 数据库（AES 加密） | 无外溢；轮换后重测连通性 |
| git 访问令牌（clone URL 内） | 数据库 / 存储 URL | 无外溢 |
| Webhook token | 数据库（`t_deploy_service.webhook_token`） | 需同步更新 GitHub/Gitea/GitLab 上的 webhook secret |
| API Token（`dy_`） | 数据库 | 对应机器在重建 token 前失去访问 |

### 轮换步骤（通用）

1. 生成新值（密钥用 `openssl rand -base64 48`，口令用强随机）。
2. 在源头更新机密（数据库行、服务商控制台、`.env`）。
3. 更新 server 上的 `JWT_SECRET` / 环境变量并重启：
   `docker compose up -d`（compose）或重启 JVM 进程。
4. **轮换凭据主密钥时，同时删除每个 server 实例上的 `~/.dockyard/cred.key`**——
   旧的自动生成密钥绝不能被静默复用。然后在界面上重新录入全部已存凭据
   （用新密钥重加密）。
5. 验证：登录正常、冒烟部署成功、监控正常采集。
6. 轮换 SSH 凭据或 webhook token 后，各重测一次连通性与一次 webhook 投递。
7. **清除所有旧值**：shell 历史、`.env` 文件、CI 变量、日志文件、容器镜像、
   git 历史（重写或换新仓库）。

### 弱默认防护

启动自检（`InsecureDefaultsChecker`）在 `JWT_SECRET` 或兜底超管口令命中已知
泄露默认值时快速失败。仅限一次性本地运行时，可加
`-Ddockyard.jenkins.insecure-defaults-allowed=true` 启动——生产环境严禁。

### 疑似泄露响应

1. 立即轮换 `JWT_SECRET` —— 所有已发 token 瞬间失效。
2. 轮换数据库口令与凭据主密钥；重新保存全部已存凭据（用新密钥重加密）。
3. 从机器侧轮换受管机器的 SSH 密钥/口令。
4. 排查审计记录中超出预期时间窗的登录/任务。
