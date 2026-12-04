# DockYard Deployment Quick Reference

> Complete manual: [docs/deployment.md](../docs/deployment.md) · Architecture: [docs/architecture.md](../docs/architecture.md)

镜像发布 + 服务器拉取部署的完整工具链速查。构建机执行 `build-and-push*` 把镜像推到
镜像仓库，服务器执行 `deploy-from-registry.sh` 从仓库拉取并运维。

---

## English

### 1. Prerequisites

| Role | Requirements |
|---|---|
| Build host (Windows / Linux / macOS) | Docker only — Maven/npm run inside the multi-stage Dockerfile, no local JDK/Node needed. Registry account (username/password in `.env`, scripts auto-login) |
| Deploy host (runs the containers) | Linux, Docker 20.10+, Docker Compose v2+, 2 GB+ RAM, ~10 GB disk |
| Database | MySQL 8, self-installed or managed (NOT part of compose by default); run `dockyard-server/sql/init.sql` once |
| Pipeline targets | SSH-reachable machines where DockYard deploys your apps (port 22) |

### 2. Environment configuration

Three-tier overlay (later wins): `.env` → `.env.${DEPLOY_ENV}` → CLI `--tag`.

```bash
cd deploy
cp .env.test .env           # or edit .env directly
vim .env                    # base config + registry creds + host paths
vim .env.prod               # per-env overlay: secrets (git-ignored)
```

| Key | Notes |
|---|---|
| `REGISTRY` | image registry, default `ccr.ccs.tencentyun.com/sidu` |
| `REGISTRY_USERNAME` / `REGISTRY_PASSWORD` | registry credentials (build scripts auto `docker login`) |
| `DEPLOY_ENV` | `test` / `prod`; decides which overlay is loaded |
| `SERVER_IMAGE_TAG` / `WEB_IMAGE_TAG` | default image tags (`latest`); `--tag` overrides temporarily |
| `DOCKYARD_DATASOURCE_URL` | JDBC URL of your MySQL 8 |
| `DOCKYARD_DATASOURCE_USERNAME` / `_PASSWORD` | DB account (defaults to `root`; password in the overlay) |
| `JWT_SECRET` | ≥ 32 random chars — `openssl rand -base64 48` |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `_PASSWORD` | fallback super-admin (config account) |
| `DOCKYARD_JENKINS_CRED_KEY` | ≥ 32 random chars; AES master key for stored SSH/git credentials |
| `DOCKYARD_SERVER_PORT` / `DOCKYARD_WEB_PORT` | API `6703` / console `18080` in the shipped `.env` (compose default: 6703 / 80) |

Optional keys: `JAVA_OPTS`, `HOST_DEPLOY_ROOT` (`/home/dockyard`), `HOST_BUILD_WORKSPACE` (`/opt/build-workspace`), `HOST_MAVEN_CACHE` (`/root/.m2`), `HOST_LOG_PATH` (`/home/dockyard/logs`).

### 3. Build & push images (build host)

Backend (`dockyard-server`):

```bash
cd deploy
./build-and-push.sh dockyard-server all v1.0.0   # docker build (Maven inside image) + push
./build-and-push.sh dockyard-server build        # build only, tag from SERVER_IMAGE_TAG
./build-and-push.sh list                         # list available services
```

```powershell
# Windows
.\build-and-push.ps1 dockyard-server all v1.0.0
```

Frontend (`dockyard-web`):

```bash
./build-and-push-frontend.sh --tag v1.0.0                 # production mode
./build-and-push-frontend.sh --mode preview --tag v1.0.0  # preview mode
.\build-and-push-frontend.ps1 --tag v1.0.0                # Windows
```

Both push to `${REGISTRY}/dockyard-server:<tag>` and `${REGISTRY}/dockyard-web:<tag>`.
The Dockerfiles are self-contained multi-stage builds — Maven/npm run inside Docker,
so the build host needs no JDK/Node/Maven.

### 4. Deploy (deploy host)

First time:

```bash
mysql -u root -p < dockyard-server/sql/init.sql    # once per MySQL instance
# upload the whole deploy/ dir (and dockyard-server/sql/ if enabling the mysql block)
scp -r deploy root@your-server:/home/dockyard/

cd /home/dockyard/deploy
./deploy-from-registry.sh update                      # interactive service picker
./deploy-from-registry.sh update dockyard-server      # backend only
./deploy-from-registry.sh update dockyard-web --tag v1.0.0
./deploy-from-registry.sh start                       # full stack up (pulls images)
```

`update` flow: load env (three-tier) → pre-flight checks (docker socket, host bind
paths) → `docker compose pull` → stop & remove old container → `up -d` → wait for
`/actuator/health` to report `UP`.

### 5. Ports & firewall

| Port | Protocol | Purpose |
|---|---|---|
| `DOCKYARD_WEB_PORT` (18080) | TCP | Web console (nginx) |
| `DOCKYARD_SERVER_PORT` (6703) | TCP | REST API + SSE log stream |

Nothing else must be public. Deploy targets need port 22 open **from the server**.
Terminate HTTPS on your own reverse proxy (`deploy/dockyard-web/nginx.conf` is the
sample: SSE-friendly, static assets cached, SPA no-cache).

### 6. Operations

```bash
./deploy-from-registry.sh status                    # container status + access URLs
./deploy-from-registry.sh logs dockyard-server      # follow server logs
./deploy-from-registry.sh restart dockyard-server   # restart a single service
./deploy-from-registry.sh stop                      # stop the whole stack
```

Server container logs also land in `${HOST_LOG_PATH}/server/`.

### 7. Verify the deployment

```bash
./deploy-from-registry.sh status
docker exec dockyard-server curl -s http://localhost:6703/actuator/health   # {"status":"UP"}
curl -I http://localhost:${DOCKYARD_WEB_PORT:-80}
```

Then open the console, log in with the fallback admin, and run a smoke deploy:
add a server (SSH test) → create a pipeline → deploy → watch the SSE log stream →
roll back.

### 8. Directory layout

```
deploy/
├── .env / .env.prod / .env.test    # base + overlays (secrets git-ignored)
├── docker-compose.yml              # server + web (MySQL block commented out)
├── build-and-push.sh/.ps1          # backend image build & push
├── build-and-push-frontend.sh/.ps1 # frontend (dockyard-web) image build & push
├── deploy-from-registry.sh         # server-side pull & operations
├── dockyard-server/
│   └── Dockerfile                  # backend multi-stage build (context = repo root)
└── dockyard-web/
    ├── Dockerfile                  # frontend build + nginx (context = repo root)
    └── nginx.conf                  # static hosting + /api reverse proxy
```

Runtime directories on the deploy host (`HOST_*` variables):

```
/home/dockyard/             # HOST_DEPLOY_ROOT — pipeline deploy tree
/opt/build-workspace/       # HOST_BUILD_WORKSPACE — pipeline checkout dir
/root/.m2/                  # HOST_MAVEN_CACHE — shared Maven repo cache
/home/dockyard/logs/server  # server logs (log4j2)
```

The bind-mount paths MUST be identical inside and outside the server container —
pipeline steps invoke the HOST dockerd with the same absolute paths.

### 9. Notes & pitfalls

1. Placeholder secrets make the server exit at startup (`InsecureDefaultsChecker`) — fill every secret.
2. `DOCKYARD_JENKINS_CRED_KEY` must stay stable: rotating it (or migrating an old database) without the OLD key makes stored credentials undecryptable.
3. Production: pin versions (`--tag v1.0.0`) instead of `latest`; roll back by `update <svc> --tag <old>`.
4. `.env`, `.env.prod`, `.env.test` are git-ignored — never commit real secrets.
5. Pipeline `docker build` steps inside the server container need the classic builder; `DOCKER_BUILDKIT=0` is already baked into the image.
6. All `.sh` scripts must run under bash (`./xxx.sh ...`), not `sh`.

---

## 简体中文

### 1. 前置条件

| 角色 | 要求 |
|---|---|
| 构建机（Windows / Linux / macOS） | 只需 Docker——Maven/npm 在多阶段 Dockerfile 内执行，本机无需 JDK/Node/Maven；镜像仓库账号（凭据写入 `.env`，脚本自动登录） |
| 部署机（运行容器） | Linux，Docker 20.10+、Docker Compose v2+，内存 2GB+，磁盘约 10GB |
| 数据库 | MySQL 8（自装或托管，compose 默认不启动 MySQL）；执行一次 `dockyard-server/sql/init.sql` |
| 流水线目标机 | DockYard 向其部署应用的 SSH 可达机器（端口 22） |

### 2. 环境配置

三级叠加（后者覆盖前者）：`.env` → `.env.${DEPLOY_ENV}` → 命令行 `--tag`。

```bash
cd deploy
cp .env.test .env           # 或直接编辑 .env
vim .env                    # 基础配置 + 仓库凭据 + 宿主机路径
vim .env.prod               # 每环境覆盖文件：机密（已被 gitignore）
```

| 配置项 | 说明 |
|---|---|
| `REGISTRY` | 镜像仓库地址，默认 `ccr.ccs.tencentyun.com/sidu` |
| `REGISTRY_USERNAME` / `REGISTRY_PASSWORD` | 仓库凭据（构建脚本自动 `docker login`） |
| `DEPLOY_ENV` | `test` / `prod`，决定叠加哪个覆盖文件 |
| `SERVER_IMAGE_TAG` / `WEB_IMAGE_TAG` | 默认镜像标签（`latest`）；`--tag` 可临时覆盖 |
| `DOCKYARD_DATASOURCE_URL` | MySQL 8 的 JDBC 地址 |
| `DOCKYARD_DATASOURCE_USERNAME` / `_PASSWORD` | 数据库账号（默认 `root`；密码放覆盖文件） |
| `JWT_SECRET` | ≥ 32 个随机字符——`openssl rand -base64 48` |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `_PASSWORD` | 兜底超管（配置账号） |
| `DOCKYARD_JENKINS_CRED_KEY` | ≥ 32 个随机字符；已存 SSH/git 凭据的 AES 主密钥 |
| `DOCKYARD_SERVER_PORT` / `DOCKYARD_WEB_PORT` | 随附 `.env` 中为 API `6703` / 控制台 `18080`（compose 默认 6703 / 80） |

可选配置：`JAVA_OPTS`、`HOST_DEPLOY_ROOT`（`/home/dockyard`）、`HOST_BUILD_WORKSPACE`（`/opt/build-workspace`）、`HOST_MAVEN_CACHE`（`/root/.m2`）、`HOST_LOG_PATH`（`/home/dockyard/logs`）。

### 3. 构建并推送镜像（构建机）

后端（`dockyard-server`）：

```bash
cd deploy
./build-and-push.sh dockyard-server all v1.0.0   # docker build（Maven 在镜像内）+ 推送
./build-and-push.sh dockyard-server build        # 仅构建，tag 取 SERVER_IMAGE_TAG
./build-and-push.sh list                         # 查看可用服务
```

```powershell
# Windows
.\build-and-push.ps1 dockyard-server all v1.0.0
```

前端（`dockyard-web`）：

```bash
./build-and-push-frontend.sh --tag v1.0.0                 # production 模式
./build-and-push-frontend.sh --mode preview --tag v1.0.0  # preview 模式
.\build-and-push-frontend.ps1 --tag v1.0.0                # Windows
```

分别推送到 `${REGISTRY}/dockyard-server:<tag>` 与 `${REGISTRY}/dockyard-web:<tag>`。
两个 Dockerfile 均为自包含多阶段构建——Maven/npm 在 Docker 内执行，构建机无需
JDK/Node/Maven。

### 4. 部署（部署机）

首次部署：

```bash
mysql -u root -p < dockyard-server/sql/init.sql    # 每个 MySQL 实例执行一次
# 上传整个 deploy 目录（启用内置 mysql 块时一并上传 dockyard-server/sql/）
scp -r deploy root@your-server:/home/dockyard/

cd /home/dockyard/deploy
./deploy-from-registry.sh update                      # 交互式选择服务
./deploy-from-registry.sh update dockyard-server      # 仅更新后端
./deploy-from-registry.sh update dockyard-web --tag v1.0.0
./deploy-from-registry.sh start                       # 全套启动（拉取镜像）
```

`update` 流程：加载 env（三级叠加）→ 前置检查（docker socket、宿主机 bind 路径）→
`docker compose pull` → 停止并移除旧容器 → `up -d` → 等待 `/actuator/health` 返回 `UP`。

### 5. 端口与防火墙

| 端口 | 协议 | 用途 |
|---|---|---|
| `DOCKYARD_WEB_PORT`（18080） | TCP | Web 控制台（nginx） |
| `DOCKYARD_SERVER_PORT`（6703） | TCP | REST API + SSE 日志流 |

其余端口无需对外开放。部署目标机只需对 **server** 开放 22 端口。HTTPS 由你自己的
反向代理终结（`deploy/dockyard-web/nginx.conf` 为示例：SSE 友好、静态资源缓存、
SPA no-cache）。

### 6. 常用运维

```bash
./deploy-from-registry.sh status                    # 容器状态 + 访问地址
./deploy-from-registry.sh logs dockyard-server      # 跟踪 server 日志
./deploy-from-registry.sh restart dockyard-server   # 重启单个服务
./deploy-from-registry.sh stop                      # 全套停止
```

server 容器日志同时落在 `${HOST_LOG_PATH}/server/`。

### 7. 验证部署

```bash
./deploy-from-registry.sh status
docker exec dockyard-server curl -s http://localhost:6703/actuator/health   # {"status":"UP"}
curl -I http://localhost:${DOCKYARD_WEB_PORT:-80}
```

然后打开控制台，用兜底管理员登录，跑一次冒烟部署：添加服务器（SSH 测试）→ 创建
流水线 → 部署 → 观察 SSE 日志流 → 回滚。

### 8. 目录结构

```
deploy/
├── .env / .env.prod / .env.test    # 基础 + 覆盖文件（机密已被 gitignore）
├── docker-compose.yml              # server + web（MySQL 块默认注释）
├── build-and-push.sh/.ps1          # 后端镜像构建推送
├── build-and-push-frontend.sh/.ps1 # 前端（dockyard-web）镜像构建推送
├── deploy-from-registry.sh         # 服务器端从仓库拉取部署 / 运维
├── dockyard-server/
│   └── Dockerfile                  # 后端多阶段构建（context = 仓库根）
└── dockyard-web/
    ├── Dockerfile                  # 前端构建 + nginx（context = 仓库根）
    └── nginx.conf                  # 静态托管 + /api 反代
```

部署机上的运行时目录（`HOST_*` 变量）：

```
/home/dockyard/             # HOST_DEPLOY_ROOT——流水线部署树
/opt/build-workspace/       # HOST_BUILD_WORKSPACE——流水线检出目录
/root/.m2/                  # HOST_MAVEN_CACHE——共享 Maven 仓库缓存
/home/dockyard/logs/server  # server 日志（log4j2）
```

bind mount 路径必须与 server 容器内外完全一致——流水线步骤以相同绝对路径调用
宿主机 dockerd。

### 9. 注意事项

1. 机密为占位值时 server 启动即退出（`InsecureDefaultsChecker`）——填好所有机密项。
2. `DOCKYARD_JENKINS_CRED_KEY` 必须保持稳定：轮换它（或迁移旧库数据）时若不用旧密钥，已存凭据将无法解密。
3. 生产环境固定版本号（`--tag v1.0.0`），不要用 `latest`；回滚用 `update <服务> --tag <旧版本>`。
4. `.env`、`.env.prod`、`.env.test` 已被 gitignore——绝不要提交真实机密。
5. server 容器内的流水线 `docker build` 步骤需要经典构建器；镜像内已内置 `DOCKER_BUILDKIT=0`。
6. 所有 `.sh` 脚本必须用 bash 执行（`./xxx.sh ...`），不支持 `sh`。
