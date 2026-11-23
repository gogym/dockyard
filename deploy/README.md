# DockYard Deployment Quick Reference

> Complete manual: [docs/deployment.md](../docs/deployment.md) · Architecture: [docs/architecture.md](../docs/architecture.md)

## English

### 1. Prerequisites

| Role | Requirements |
|---|---|
| Deploy host (runs the containers) | Linux, Docker 20.10+, Docker Compose v2+, 2 GB+ RAM, ~10 GB disk |
| Build host (image mode only) | Docker only — Maven/npm run inside the multi-stage build; on Windows use `build.ps1` |
| Database | MySQL 8, self-installed or managed (NOT part of compose by default); run `dockyard-server/sql/init.sql` once |
| Pipeline targets | SSH-reachable machines where DockYard deploys your apps (port 22) |

### 2. Environment configuration

```bash
cd deploy
vim .env                    # base config (non-secret values + host paths)
vim .env.prod               # per-env overlay: secrets (git-ignored)
```

Loading order (later wins): `.env` → `.env.${DEPLOY_ENV}` → CLI flags (`--env` / `--tag`).

Mandatory keys (the server refuses to start on placeholders or missing values):

| Key | Notes |
|---|---|
| `DOCKYARD_DATASOURCE_URL` | JDBC URL of your MySQL 8, e.g. `jdbc:mysql://172.16.0.7:3306/dockyard?useUnicode=true&useSSL=false&serverTimezone=Asia/Shanghai` |
| `DOCKYARD_DATASOURCE_USERNAME` / `_PASSWORD` | DB account (username defaults to `root`; put the password in the overlay) |
| `JWT_SECRET` | ≥ 32 random chars — `openssl rand -base64 48`; rotating it invalidates every issued token |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `_PASSWORD` | fallback super-admin (config account) |
| `DOCKYARD_JENKINS_CRED_KEY` | ≥ 32 random chars; AES master key for stored SSH/git credentials |
| `SERVER_PORT` / `WEB_PORT` | API `6703` / console `9092` in the shipped `.env` (compose defaults: 6703 / 8080) |

Optional keys:

| Key | Effect |
|---|---|
| `REGISTRY` + `REGISTRY_USERNAME` / `REGISTRY_PASSWORD` | enables image mode (pull instead of local build) and `--push` in build scripts |
| `IMAGE_TAG` | default tag when `--tag` is not given (latest) |
| `HOST_DEPLOY_ROOT` | `/home/dockyard` — pipeline deploy tree on the host |
| `HOST_BUILD_WORKSPACE` | `/opt/build-workspace` — pipeline checkout directory |
| `HOST_MAVEN_CACHE` | `/root/.m2` — shared Maven repository cache |
| `HOST_LOG_PATH` | `/home/dockyard/logs` — server logs |

### 3. Build images (build host)

```bash
cd deploy
./build.sh all                        # server + web, tag latest, local tags only
./build.sh all --tag v1.0.0 --push    # REGISTRY configured -> login + push
.\build.ps1 all --tag v1.0.0 --push   # Windows / PowerShell equivalent
```

Without `REGISTRY`, images are tagged `dockyard-server:<tag>` / `dockyard-web:<tag>`
locally — exactly the tags compose expects in source mode.

### 4. Deploy (deploy host)

First time:

```bash
mysql -u root -p < dockyard-server/sql/init.sql    # once per MySQL instance
cd deploy && vim .env .env.prod                    # create per section 2, fill every secret
./deploy.sh update --env prod                      # or plain ./deploy.sh update (uses DEPLOY_ENV)
```

Everyday updates:

```bash
./deploy.sh update                  # source mode: compose up -d --build
./deploy.sh update --tag v1.0.0     # image mode: docker pull + up -d --no-build
./deploy.sh update --env test       # switch environment overlay
./deploy.sh update server           # single service
```

Modes are automatic: `REGISTRY` unset → images build on the deploy host
(no JDK/Node/Maven needed); `REGISTRY` set → pre-built images are pulled.
`update` runs pre-flight checks (docker socket, host paths) and waits for
`/actuator/health` to report `UP`.

### 5. Ports & firewall

| Port | Protocol | Purpose |
|---|---|---|
| `WEB_PORT` (9092) | TCP | Web console (nginx) |
| `SERVER_PORT` (6703) | TCP | REST API + SSE log stream |

Nothing else must be public. Deploy targets need port 22 open **from the
server**. Terminate HTTPS on your own reverse proxy (`deploy/nginx.conf` is
the sample: SSE-friendly, static assets cached, SPA no-cache).

### 6. Operations

```bash
./deploy.sh status            # container status + access URLs
./deploy.sh logs server       # follow server logs
./deploy.sh logs web          # follow web logs
./deploy.sh restart server
./deploy.sh down              # stop and remove (named volume preserved)
```

Server container logs also land in `${HOST_LOG_PATH}/server/`.

### 7. Directory layout

```
deploy/
├── .env / .env.prod / .env.test    # base + overlays (secrets git-ignored)
├── docker-compose.yml              # server + web (MySQL block commented out)
├── Dockerfile.server / Dockerfile.web
├── nginx.conf                      # console reverse proxy sample
├── build.sh / build.ps1            # image build (+ optional push)
└── deploy.sh                       # deploy & operations
```

On the deploy host (`HOST_*` variables):

```
/home/dockyard/             # HOST_DEPLOY_ROOT — pipeline deploy tree
/opt/build-workspace/       # HOST_BUILD_WORKSPACE — pipeline checkout dir
/root/.m2/                  # HOST_MAVEN_CACHE — shared Maven repo cache
/home/dockyard/logs/server  # server logs (log4j2)
```

The bind-mount paths MUST be identical inside and outside the server
container — pipeline steps invoke the HOST dockerd with the same absolute
paths.

### 8. Verify the deployment

```bash
./deploy.sh status
curl http://localhost:6703/actuator/health    # {"status":"UP"}
```

Then open `http://<host>:9092`, log in with the fallback admin, and run a
smoke deploy: add a server (SSH test) → create a pipeline → deploy → watch
the SSE log stream → roll back.

### 9. Notes & pitfalls

1. Placeholder secrets make the server exit at startup (`InsecureDefaultsChecker`) — fill every `CHANGE_ME_*`.
2. `DOCKYARD_JENKINS_CRED_KEY` must stay stable: rotating it (or migrating an old database) without the OLD key makes stored credentials undecryptable.
3. Production: pin versions (`--tag v1.0.0`) instead of `latest`.
4. `.env`, `.env.prod`, `.env.test` are git-ignored — never commit real secrets.
5. Pipeline `docker build` steps inside the server container need the classic builder; `DOCKER_BUILDKIT=0` is already baked into the image.
6. `deploy.sh` must run under bash (`./deploy.sh ...`), not `sh`.

---

## 简体中文

### 1. 前置条件

| 角色 | 要求 |
|---|---|
| 部署机（运行容器） | Linux，Docker 20.10+、Docker Compose v2+，内存 2GB+，磁盘约 10GB |
| 构建机（仅镜像模式需要） | 只需 Docker——Maven/npm 在多阶段构建容器内执行；Windows 用 `build.ps1` |
| 数据库 | MySQL 8（自装或托管，compose 默认不启动 MySQL）；执行一次 `dockyard-server/sql/init.sql` |
| 流水线目标机 | DockYard 向其部署应用的 SSH 可达机器（端口 22） |

### 2. 环境配置

```bash
cd deploy
vim .env                    # 基础配置（非机密值 + 宿主机路径）
vim .env.prod               # 每环境覆盖文件：机密（已被 gitignore）
```

加载顺序（后者覆盖前者）：`.env` → `.env.${DEPLOY_ENV}` → CLI 参数（`--env` / `--tag`）。

必填项（占位值或缺失时 server 拒绝启动）：

| 配置项 | 说明 |
|---|---|
| `DOCKYARD_DATASOURCE_URL` | MySQL 8 的 JDBC 地址，如 `jdbc:mysql://172.16.0.7:3306/dockyard?useUnicode=true&useSSL=false&serverTimezone=Asia/Shanghai` |
| `DOCKYARD_DATASOURCE_USERNAME` / `_PASSWORD` | 数据库账号（用户名默认 `root`；密码放覆盖文件） |
| `JWT_SECRET` | ≥ 32 个随机字符——`openssl rand -base64 48`；轮换即可使全部已发 token 失效 |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `_PASSWORD` | 兜底超管（配置账号） |
| `DOCKYARD_JENKINS_CRED_KEY` | ≥ 32 个随机字符；已存 SSH/git 凭据的 AES 主密钥 |
| `SERVER_PORT` / `WEB_PORT` | 随附 `.env` 中为 API `6703` / 控制台 `9092`（compose 默认 6703 / 8080） |

可选配置：

| 配置项 | 作用 |
|---|---|
| `REGISTRY` + `REGISTRY_USERNAME` / `REGISTRY_PASSWORD` | 启用镜像模式（拉取替代本地构建）及构建脚本 `--push` |
| `IMAGE_TAG` | 未传 `--tag` 时的默认 tag（latest） |
| `HOST_DEPLOY_ROOT` | `/home/dockyard`——流水线部署树 |
| `HOST_BUILD_WORKSPACE` | `/opt/build-workspace`——流水线检出目录 |
| `HOST_MAVEN_CACHE` | `/root/.m2`——共享 Maven 仓库缓存 |
| `HOST_LOG_PATH` | `/home/dockyard/logs`——server 日志 |

### 3. 构建镜像（构建机）

```bash
cd deploy
./build.sh all                        # server + web，tag latest，仅本地 tag
./build.sh all --tag v1.0.0 --push    # 已配置 REGISTRY -> 登录 + 推送
.\build.ps1 all --tag v1.0.0 --push   # Windows / PowerShell 等价版本
```

未配置 `REGISTRY` 时，镜像仅打本地 tag `dockyard-server:<tag>` /
`dockyard-web:<tag>`——正是源码模式下 compose 期望的镜像名。

### 4. 部署（部署机）

首次部署：

```bash
mysql -u root -p < dockyard-server/sql/init.sql    # 每个 MySQL 实例执行一次
cd deploy && vim .env .env.prod                    # 按第 2 节创建并填齐机密
./deploy.sh update --env prod                      # 或直接 ./deploy.sh update（取 .env 的 DEPLOY_ENV）
```

日常更新：

```bash
./deploy.sh update                  # 源码模式：compose up -d --build
./deploy.sh update --tag v1.0.0     # 镜像模式：docker pull + up -d --no-build
./deploy.sh update --env test       # 切换环境覆盖
./deploy.sh update server           # 单服务
```

模式自动判定：`REGISTRY` 未配置 → 在部署机本地构建镜像（无需 JDK/Node/Maven）；
已配置 → 拉取预构建镜像。`update` 会执行前置检查（docker socket、宿主机路径）
并等待 `/actuator/health` 返回 `UP`。

### 5. 端口与防火墙

| 端口 | 协议 | 用途 |
|---|---|---|
| `WEB_PORT`（9092） | TCP | Web 控制台（nginx） |
| `SERVER_PORT`（6703） | TCP | REST API + SSE 日志流 |

其余端口无需对外开放。部署目标机只需对 **server** 开放 22 端口。HTTPS 由你
自己的反向代理终结（`deploy/nginx.conf` 为示例：SSE 友好、静态资源缓存、
SPA no-cache）。

### 6. 常用运维

```bash
./deploy.sh status            # 容器状态 + 访问地址
./deploy.sh logs server       # 跟踪 server 日志
./deploy.sh logs web          # 跟踪 web 日志
./deploy.sh restart server
./deploy.sh down              # 停止并移除容器（命名卷保留）
```

server 容器日志同时落在 `${HOST_LOG_PATH}/server/`。

### 7. 目录结构

```
deploy/
├── .env / .env.prod / .env.test    # 基础 + 覆盖文件（机密已被 gitignore）
├── docker-compose.yml              # server + web（MySQL 块默认注释）
├── Dockerfile.server / Dockerfile.web
├── nginx.conf                      # 控制台反代示例
├── build.sh / build.ps1            # 镜像构建（可选推送）
└── deploy.sh                       # 部署与运维
```

部署机上的运行时目录（`HOST_*` 变量）：

```
/home/dockyard/             # HOST_DEPLOY_ROOT——流水线部署树
/opt/build-workspace/       # HOST_BUILD_WORKSPACE——流水线检出目录
/root/.m2/                  # HOST_MAVEN_CACHE——共享 Maven 仓库缓存
/home/dockyard/logs/server  # server 日志（log4j2）
```

bind mount 路径必须与 server 容器内外完全一致——流水线步骤以相同绝对路径
调用宿主机 dockerd。

### 8. 验证部署

```bash
./deploy.sh status
curl http://localhost:6703/actuator/health    # {"status":"UP"}
```

然后打开 `http://<host>:9092`，用兜底管理员登录，跑一次冒烟部署：
添加服务器（SSH 测试）→ 创建流水线 → 部署 → 观察 SSE 日志流 → 回滚。

### 9. 注意事项

1. 机密是占位值时 server 启动即退出（`InsecureDefaultsChecker`）——填好所有 `CHANGE_ME_*`。
2. `DOCKYARD_JENKINS_CRED_KEY` 必须保持稳定：轮换它（或迁移旧库数据）时若不用旧密钥，已存凭据将无法解密。
3. 生产环境固定版本号（`--tag v1.0.0`），不要用 `latest`。
4. `.env`、`.env.prod`、`.env.test` 已被 gitignore——绝不要提交真实机密。
5. server 容器内的流水线 `docker build` 步骤需要经典构建器；镜像内已内置 `DOCKER_BUILDKIT=0`。
6. `deploy.sh` 必须用 bash 执行（`./deploy.sh ...`），不支持 `sh`。
