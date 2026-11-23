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

The web image is built from `dockyard-web/` (`deploy/Dockerfile.web`) and the server
image from `dockyard-server/` (`deploy/Dockerfile.server`). From inside the compose
network, reach a host-installed MySQL via `host.docker.internal:3306`
(Windows/macOS) or your Linux host IP.

### Build & deploy scripts

Two helper scripts ship in `deploy/` (plus a PowerShell twin, `build.ps1`,
for Windows build hosts):

```bash
# Build host: build images (Maven/npm run inside Docker; no JDK/Node needed)
./build.sh all --tag v1.0.0            # add --push once REGISTRY is configured
.\build.ps1 all --tag v1.0.0 --push    # Windows equivalent

# Deploy host: deploy / upgrade / operate
./deploy.sh update                     # source mode (REGISTRY unset): compose up -d --build
./deploy.sh update --env prod          # load the .env.prod overlay
./deploy.sh update --tag v1.0.0        # image mode (REGISTRY set): pull + up -d --no-build
./deploy.sh status | logs server       # operations
```

The deploy mode follows `REGISTRY` in `.env`: unset = images are built on the
deploy host; set = pre-built images are pulled from the registry. `deploy.sh
update` also runs pre-flight checks (docker socket, host paths) and waits for
`/actuator/health` to report `UP`.

### Multi-environment overlays

Keep a base `.env` plus per-env overlay files (e.g. `.env.prod`, `.env.test`,
both git-ignored) and load them in order — later files override earlier keys:

```bash
docker compose --env-file .env --env-file .env.prod up -d     # production
docker compose --env-file .env --env-file .env.test up -d     # test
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

web 镜像由 `dockyard-web/` 构建（`deploy/Dockerfile.web`），server 镜像由 `dockyard-server/`
构建（`deploy/Dockerfile.server`）。compose 网络内访问宿主机 MySQL 用
`host.docker.internal:3306`（Windows/macOS）或 Linux 宿主机 IP。

### 构建与部署脚本

`deploy/` 自带两个脚本（Windows 构建机另有等价的 `build.ps1`）：

```bash
# 构建机：构建镜像（Maven/npm 在 Docker 内执行，本机无需 JDK/Node）
./build.sh all --tag v1.0.0            # 配置 REGISTRY 后可加 --push 推送
.\build.ps1 all --tag v1.0.0 --push    # Windows 等价版本

# 部署机：部署 / 升级 / 运维
./deploy.sh update                     # 源码模式（未配置 REGISTRY）：compose up -d --build
./deploy.sh update --env prod          # 加载 .env.prod 覆盖
./deploy.sh update --tag v1.0.0        # 镜像模式（已配置 REGISTRY）：pull + up -d --no-build
./deploy.sh status | logs server       # 运维命令
```

部署模式由 `.env` 中的 `REGISTRY` 决定：留空 = 在部署本机构建镜像；填写 =
从镜像仓库拉取预构建镜像。`deploy.sh update` 还会执行前置检查（docker
socket、宿主机路径）并等待 `/actuator/health` 返回 `UP`。

### 多环境覆盖配置

基础 `.env` + 每环境覆盖文件（如 `.env.prod`、`.env.test`，均被 gitignore），
按顺序加载——后加载的键覆盖先前的：

```bash
docker compose --env-file .env --env-file .env.prod up -d     # 生产
docker compose --env-file .env --env-file .env.test up -d     # 测试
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
