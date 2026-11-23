# DockYard

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-17-orange.svg)](dockyard-server/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.x-brightgreen.svg)](dockyard-server/pom.xml)
[![Vue](https://img.shields.io/badge/Vue-3.x-42b883.svg)](dockyard-web/package.json)

[English](README.md) | **简体中文**

DockYard（码坞）是一个轻量级的自托管部署平台。它把一台机器——Linux 或
Windows、有无 Docker 皆可——加上可选的远程目标机，变成一条完整的 CI/CD
流水线：git 拉取源码、Maven 构建、镜像构建并经 SSH 直传（无需镜像仓库）、
容器或主机进程部署，浏览器内实时查看流水线日志。

适合那些觉得全功能 CI/CD 系统运维成本过高、但又已经超出手写脚本和人工发布
能力的团队。

## 功能特性

- **部署流水线**：git 源码拉取（JGit）→ Maven 构建（容器内或主机工具链）→
  Docker 镜像构建与 SSH 直传 → `docker run` / `docker compose` / 主机进程部署。
- **部署任务**：任务队列（运行中冲突保护）、SSE 实时日志、任务日志持久化、
  一键回滚。
- **服务器管理**：SSH 服务器、凭据加密存储（AES，`enc1:` 前缀）、内置平台
  本机记录与自动探测、删除前引用检查、连通性测试。
- **工具链**：JDK / Maven / Node / Gradle 注册，远程探测命令（Linux/macOS 走
  POSIX、Windows 盘符路径走 cmd），环境变量前缀注入。
- **资源监控**：Linux（`/proc`）与 Windows（PowerShell/CIM）双协议采集，平台
  本机经 Java API 免 SSH 直接采集，指标历史与阈值告警规则。
- **Webhook 触发**：GitHub / Gitea / GitLab 的 push 与 tag 事件，分支匹配
  （精确 / 前缀通配），运行中冲突跳过。
- **通知**：可插拔 IM 渠道，专用有界线程池异步投递——下游卡死不会反向拖垮部署。
- **管理控制台**：环境、服务、角色与权限点、审计记录、滑块验证码、API Token
  （`dy_` 前缀）。

## 架构

```
┌──────────────────────────────────────────────────────────────────┐
│  浏览器（dockyard-web/ — Vue 3 + Vite + Arco Design）              │
│  REST /api/* + SSE /api/deploy/tasks/{id}/logs                   │
└───────────────▲──────────────────────────────▲───────────────────┘
                │ HTTP                         │ SSE
┌───────────────┴──────────────────────────────┴───────────────────┐
│  DockYard server（dockyard-server/ — Spring Boot 3，Java 17）      │
│  ├─ module/auth      登录、验证码、用户、角色、API Token          │
│  ├─ module/server    SSH 服务器、平台本机、凭据                   │
│  ├─ module/service   可部署服务（run/compose/主机进程）           │
│  ├─ module/deploy    任务引擎、流水线步骤、日志、通知             │
│  ├─ module/toolchain JDK/Maven/Node/Gradle 注册与探测            │
│  ├─ module/monitor   指标采集、告警                              │
│  ├─ module/webhook   GitHub/Gitea/GitLab push 触发               │
│  ├─ module/env       环境分组                                    │
│  ├─ ssh/             SSH 执行器、AES 凭据加密                    │
│  └─ config/          安全、JSON、InsecureDefaultsChecker         │
└──────┬────────────────────┬─────────────────────┬───────────────┘
       │ JDBC               │ SSH / 命令           │ git
┌──────▼──────┐   ┌─────────▼──────────┐   ┌───────▼───────┐
│   MySQL 8   │   │ 构建/目标机（免     │   │  Git 远端     │
│  (dockyard) │   │ agent，纯 SSH）    │   │ (GitHub/Gitea │
│             │   │                    │   │  /GitLab)     │
└─────────────┘   └────────────────────┘   └───────────────┘
```

构建机与部署目标通过普通 SSH 访问——无需安装任何 agent。平台本机自身也是
一等记录，通过 Java API 采集自己的指标。

## 快速开始（Docker Compose）

```bash
git clone https://github.com/gogym/dockyard.git
cd dockyard
# 1. 准备自装的 MySQL 8 并初始化 schema（dockyard 库；compose 默认不启动
#    MySQL 容器——如需容器化请启用 deploy/docker-compose.yml 内的 mysql 注释块）
mysql -u root -p < dockyard-server/sql/init.sql
cd deploy
# 2. 创建 .env（可选加 .env.prod 覆盖文件）：每个变量的说明见 deploy/README.md——
#    填齐全部机密，并把 DOCKYARD_DATASOURCE_URL 指向你的 MySQL
#    （compose 网络内访问宿主机 MySQL 用 host.docker.internal:3306）
docker compose up -d
```

然后打开 `http://localhost:8080`（nginx 托管前端控制台并把 `/api` 反代到
server），使用 `.env` 中配置的管理员账号登录。

必需环境变量（全部强制、无默认值——见 [deploy/README.md](deploy/README.md)）：

| 变量 | 用途 |
|---|---|
| `DOCKYARD_DATASOURCE_URL` | 指向自装 MySQL 8 的 JDBC 地址，如 `jdbc:mysql://host.docker.internal:3306/dockyard` |
| `DOCKYARD_DATASOURCE_USERNAME` / `DOCKYARD_DATASOURCE_PASSWORD` | 数据库凭据 |
| `JWT_SECRET` | ≥ 32 个随机字符；轮换即可使全部 token 失效 |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `DOCKYARD_JENKINS_LOGIN_PASSWORD` | 兜底超管账号 |

server 使用占位机密会拒绝启动（`InsecureDefaultsChecker`），缺少环境变量时
快速失败并给出可读的错误信息。

## 手动部署

1. 构建后端：`cd dockyard-server && mvn -DskipTests package`
2. 准备 MySQL：执行 `dockyard-server/sql/init.sql`（创建 `dockyard` 库）
3. 以 prod profile 与上述环境变量启动：
   `java -jar target/dockyard-server-1.0.0.jar --spring.profiles.active=prod`
4. 构建前端：`cd dockyard-web && npm run build`，用 nginx 托管 `dockyard-web/dist` 并把 `/api`
   反代到 `localhost:6703`（示例配置见 `deploy/nginx.conf`）。

偏好脚本？`deploy/build.sh`（Windows 用 `build.ps1`）+ `deploy/deploy.sh` 可自动化
Docker Compose 部署路径——见[部署手册](docs/deployment.md)。

## 安全设计

- 口令 BCrypt 加盐哈希（前端提交 SHA-256 摘要而非明文）；JWT token 携带失效
  时间戳；API Token 使用 `dy_` 前缀，与控制台会话独立验证。
- 凭据落库 AES 加密（`enc1:` 前缀），列表/详情接口永不返回（仅掩码）。
- 命令拼装在执行期做字符集校验——变量名、tag、JVM 参数在拼接进 shell 命令
  前即被拒绝，即使这些值是在校验收紧之前入库的历史数据也一样。
- 超出 JavaScript 安全整数范围的 Long ID 序列化为字符串。
- 匿名路径清单最小化；`/actuator/health` 仅暴露状态。
- 线上机密轮换操作指引见 `docs/secret-rotation.md`。

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5、MyBatis-Plus、JGit、JSch、jjwt、Springdoc |
| 前端 | Vue 3、Vite、Arco Design Vue、Pinia、Vitest |
| 存储 | MySQL 8 |

## 文档

- [README (English)](README.md)
- [部署手册](docs/deployment.md)
- [部署速查](deploy/README.md)
- [API 文档](docs/api.md)（springdoc OpenAPI，dev profile 下开启）
- [机密轮换](docs/secret-rotation.md)
- [架构说明](docs/architecture.md)
- [变更日志](CHANGELOG.zh-CN.md) · [贡献指南](CONTRIBUTING.zh-CN.md) · [许可证](LICENSE)

## 许可证

基于 [Apache License 2.0](LICENSE) 开源。
