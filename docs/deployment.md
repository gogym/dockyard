# Deployment Guide / 部署手册

**English** | [简体中文](#简体中文)

---

## English

### Topology

- `dockyard-web` (nginx): serves the built console and reverse-proxies `/api`
  to the server.
- `dockyard-server` (Spring Boot, port 6703): the only component talking to
  MySQL, SSH targets, and git remotes.
- Your own MySQL 8 (self-installed or managed — compose does NOT start it by
  default): schema initialized once from `dockyard-server/sql/init.sql`.

### Compose deployment (recommended)

Compose starts only the server and web images — MySQL is NOT included.
Prepare your own MySQL 8 first (a commented-out `mysql` service inside
`docker-compose.yml` can be enabled if you prefer a compose-managed database):

```bash
# one-time: create the schema in your MySQL 8
mysql -u root -p < dockyard-server/sql/init.sql
cd deploy
vim .env    # create it (see the variable tables below); fill every secret
            # and point DOCKYARD_DATASOURCE_URL at your MySQL
docker compose up -d
```

The web image is built from `dockyard-web/` (`deploy/dockyard-web/Dockerfile`) and the server
image from `dockyard-server/` (`deploy/dockyard-server/Dockerfile`). From inside the compose
network, reach a host-installed MySQL via `host.docker.internal:3306`
(Windows/macOS) or your Linux host IP.

### Build & deploy scripts

Scripts ship in `deploy/` (each build script has a PowerShell twin for Windows
build hosts). Model mirrors open-dfs: build & push to a registry, then pull on
the server:

```bash
# Build host: build images (Maven/npm run inside Docker; no JDK/Node needed)
./build-and-push.sh dockyard-server all v1.0.0          # build + push backend
./build-and-push-frontend.sh --tag v1.0.0               # build + push frontend
.\build-and-push.ps1 dockyard-server all v1.0.0         # Windows equivalent
.\build-and-push-frontend.ps1 --tag v1.0.0              # Windows equivalent

# Deploy host: pull from the registry / upgrade / operate
./deploy-from-registry.sh update                 # interactive picker
./deploy-from-registry.sh update dockyard-server # backend only
./deploy-from-registry.sh update dockyard-web --tag v1.0.0
./deploy-from-registry.sh status | logs dockyard-server   # operations
```

Images are named `${REGISTRY}/<service>:<tag>` (compose derives it from
`REGISTRY` + `SERVER_IMAGE_TAG` / `WEB_IMAGE_TAG`). `deploy-from-registry.sh
update` runs pre-flight checks (docker socket, host paths), pulls, recreates
the container and waits for `/actuator/health` to report `UP`.

### Multi-environment overlays

Keep a base `.env` plus per-env overlay files (e.g. `.env.prod`, `.env.test`,
both git-ignored) and load them in order — later files override earlier keys:

```bash
deploy-from-registry.sh update          # DEPLOY_ENV=prod in .env -> loads .env.prod
deploy-from-registry.sh update dockyard-web --tag v1.0.0   # CLI --tag overrides
deploy-from-registry.sh start           # full stack up
```

The overlay typically carries `SPRING_PROFILES_ACTIVE`, `DOCKYARD_DATASOURCE_*`,
`JWT_SECRET`, the fallback admin account and `DOCKYARD_JENKINS_CRED_KEY`.
Host path variables (`HOST_DEPLOY_ROOT` etc.) live in the base `.env` when they
are the same across environments.

### Environment variables

Server (production profile) — all mandatory, no defaults:

| Variable | Purpose |
|---|---|
| `DOCKYARD_DATASOURCE_URL` | JDBC URL of your MySQL 8, e.g. `jdbc:mysql://host.docker.internal:3306/dockyard?useUnicode=true&characterEncoding=utf8` |
| `DOCKYARD_DATASOURCE_USERNAME` / `DOCKYARD_DATASOURCE_PASSWORD` | DB account |
| `JWT_SECRET` | ≥ 32 random chars (e.g. `openssl rand -base64 48`). Rotating it invalidates every issued token |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `DOCKYARD_JENKINS_LOGIN_PASSWORD` | fallback super-admin (config account, userId 0) |
| `DOCKYARD_JENKINS_INSECURE_DEFAULTS_ALLOWED` | set `false` (default) to keep the startup secret self-check strict |

MySQL (only if you enable the optional compose `mysql` service):

| Variable | Purpose |
|---|---|
| `MYSQL_ROOT_PASSWORD` | root password for the compose-managed MySQL |
| `MYSQL_DATABASE` | created at first start (use `dockyard`) |

### Target machine requirements

Build machines and deploy targets need only:

- SSH reachable from the server (port 22 by default), key or password auth.
- Linux: `bash`, `docker` (for container deploys), `df`/`/proc` (monitoring).
- Windows: OpenSSH server, `powershell` (monitoring/CIM), `docker` if used.
- The platform host (the machine running dockyard-server) needs nothing —
  it is detected automatically and collects metrics via Java APIs.

### Database

`dockyard-server/sql/init.sql` is the single schema script (database `dockyard`, tables
prefixed `t_deploy_`). It is idempotent for fresh installs; for upgrades, see
[CHANGELOG.md](../CHANGELOG.md).

### Upgrades

1. Pull the new version and `docker compose build`.
2. `docker compose up -d` (schema changes are additive; check the changelog).
3. Verify `/actuator/health` returns `UP` and run a smoke deploy.

Rolling back = redeploying the previous service tag from the console
(one-click) or `docker compose` with the previous image tag.

### Troubleshooting

| Symptom | Check |
|---|---|
| Server exits at startup mentioning secrets | a required env var is missing or still a placeholder |
| SSH connectivity test fails | network/firewall, `sshd` running, credentials correct |
| Chinese output garbled on Windows targets | console codepage — collection scripts use UTF-16LE `-EncodedCommand` to bypass this |
| SSE log stream stops | reverse proxy buffering — disable `proxy_buffering` for `/api` in nginx |

---

## 简体中文

### 拓扑

- `dockyard-web`（nginx）：托管构建好的控制台，并把 `/api` 反代到 server。
- `dockyard-server`（Spring Boot，端口 6703）：唯一与 MySQL、SSH 目标机、
  git 远端通信的组件。
- 自备 MySQL 8（自装或托管——compose 默认不启动 MySQL 容器）：schema 由
  `dockyard-server/sql/init.sql` 一次性初始化。

### Compose 部署（推荐）

compose 只启动 server 与 web 镜像——不含 MySQL。先准备自装 MySQL 8
（如偏好 compose 托管数据库，可启用 `docker-compose.yml` 内注释掉的
`mysql` 服务块）：

```bash
# 一次性：在你的 MySQL 中创建 schema
mysql -u root -p < dockyard-server/sql/init.sql
cd deploy
vim .env    # 按下方变量表创建 .env；填齐全部机密，并把
            # DOCKYARD_DATASOURCE_URL 指向你的 MySQL
docker compose up -d
```

web 镜像由 `dockyard-web/` 构建（`deploy/dockyard-web/Dockerfile`），server 镜像由 `dockyard-server/`
构建（`deploy/dockyard-server/Dockerfile`）。compose 网络内访问宿主机 MySQL 用
`host.docker.internal:3306`（Windows/macOS）或 Linux 宿主机 IP。

### 构建与部署脚本

`deploy/` 自带脚本（每个构建脚本都有 Windows PowerShell 等价版本），沿用
open-dfs 模型：构建并推送到镜像仓库，服务器再从仓库拉取：

```bash
# 构建机：构建镜像（Maven/npm 在 Docker 内执行，本机无需 JDK/Node）
./build-and-push.sh dockyard-server all v1.0.0          # 构建并推送后端
./build-and-push-frontend.sh --tag v1.0.0               # 构建并推送前端
.\build-and-push.ps1 dockyard-server all v1.0.0         # Windows 等价版本
.\build-and-push-frontend.ps1 --tag v1.0.0              # Windows 等价版本

# 部署机：从仓库拉取 / 升级 / 运维
./deploy-from-registry.sh update                 # 交互式选择服务
./deploy-from-registry.sh update dockyard-server # 仅更新后端
./deploy-from-registry.sh update dockyard-web --tag v1.0.0
./deploy-from-registry.sh status | logs dockyard-server   # 运维命令
```

镜像名为 `${REGISTRY}/<服务>:<tag>`（compose 由 `REGISTRY` + `SERVER_IMAGE_TAG` /
`WEB_IMAGE_TAG` 推导）。`deploy-from-registry.sh update` 会执行前置检查（docker
socket、宿主机路径）、拉取镜像、重建容器并等待 `/actuator/health` 返回 `UP`。

### 多环境覆盖配置

基础 `.env` + 每环境覆盖文件（如 `.env.prod`、`.env.test`，均被 gitignore），
按顺序加载——后加载的键覆盖先前的：

```bash
deploy-from-registry.sh update          # .env 中 DEPLOY_ENV=prod -> 加载 .env.prod
deploy-from-registry.sh update dockyard-web --tag v1.0.0   # 命令行 --tag 覆盖
deploy-from-registry.sh start           # 全套启动
```

覆盖文件通常承载 `SPRING_PROFILES_ACTIVE`、`DOCKYARD_DATASOURCE_*`、
`JWT_SECRET`、兜底管理员账号与 `DOCKYARD_JENKINS_CRED_KEY`；跨环境相同的
宿主机路径变量（`HOST_DEPLOY_ROOT` 等）放在基础 `.env` 中。

### 环境变量

server（prod profile）——全部强制、无默认值：

| 变量 | 用途 |
|---|---|
| `DOCKYARD_DATASOURCE_URL` | 指向你的 MySQL 8 的 JDBC 地址，如 `jdbc:mysql://host.docker.internal:3306/dockyard?useUnicode=true&characterEncoding=utf8` |
| `DOCKYARD_DATASOURCE_USERNAME` / `DOCKYARD_DATASOURCE_PASSWORD` | 数据库账号 |
| `JWT_SECRET` | ≥ 32 个随机字符（如 `openssl rand -base64 48`）。轮换即可使全部已发 token 失效 |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `DOCKYARD_JENKINS_LOGIN_PASSWORD` | 兜底超管（配置账号，userId 0） |
| `DOCKYARD_JENKINS_INSECURE_DEFAULTS_ALLOWED` | 置 `false`（默认）保持启动期机密自检严格 |

MySQL（仅在启用 compose 中可选的 `mysql` 服务时需要）：

| 变量 | 用途 |
|---|---|
| `MYSQL_ROOT_PASSWORD` | compose 托管 MySQL 的 root 口令 |
| `MYSQL_DATABASE` | 首次启动创建的库（使用 `dockyard`） |

### 目标机要求

构建机与部署目标只需要：

- 从 server 可达的 SSH（默认端口 22），密钥或口令认证。
- Linux：`bash`、`docker`（容器部署需要）、`df`/`/proc`（监控需要）。
- Windows：OpenSSH server、`powershell`（监控/CIM）、如用到则装 `docker`。
- 平台本机（运行 dockyard-server 的机器）什么都不需要——自动探测、
  Java API 采集指标。

### 数据库

`dockyard-server/sql/init.sql` 是唯一 schema 脚本（库名 `dockyard`，表前缀
`t_deploy_`）。全新安装幂等；升级相关变更见 [CHANGELOG.zh-CN.md](../CHANGELOG.zh-CN.md)。

### 升级

1. 拉取新版本并 `docker compose build`。
2. `docker compose up -d`（schema 变更均为增量；先查阅 changelog）。
3. 验证 `/actuator/health` 返回 `UP` 并跑一次冒烟部署。

回滚 = 在控制台用上一个 tag 一键重新部署，或 `docker compose` 指定旧镜像 tag。

### 常见问题

| 现象 | 排查 |
|---|---|
| server 启动即退出并提示机密问题 | 必需环境变量缺失或仍是占位值 |
| SSH 连通性测试失败 | 网络/防火墙、`sshd` 是否运行、凭据是否正确 |
| Windows 目标机中文输出乱码 | 控制台代码页——采集脚本用 UTF-16LE `-EncodedCommand` 绕过该问题 |
| SSE 日志流中断 | 反代缓冲——nginx 中对 `/api` 关闭 `proxy_buffering` |
