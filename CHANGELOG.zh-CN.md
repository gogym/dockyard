# 变更日志

[English](CHANGELOG.md) | **简体中文**

DockYard 的全部重要变更记录于此。

格式基于 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循[语义化版本](https://semver.org/lang/zh-CN/spec/v2.0.0.html)。

## [1.0.0] - 2026-11

首个开源版本。DockYard（码坞）是一个轻量级的自托管部署平台，把一台
Linux/Windows 机器（加上可选的远程目标机）变成一条完整的 CI/CD 流水线：
源码拉取、构建、镜像传输与容器化部署，浏览器内实时查看日志。

### 新增

- **部署流水线**：git 源码拉取（JGit）、Maven 构建（容器内或主机工具链）、
  Docker 镜像构建与 SSH 直传（无需镜像仓库）、`docker run` / `docker compose`
  部署步骤、主机进程部署。
- **部署任务**：任务队列（运行中冲突保护）、SSE 实时日志流、任务日志持久化、
  一键回滚（上一个 tag 重新部署）。
- **服务器管理**：SSH 服务器、凭据加密存储（AES，`enc1:` 前缀）、内置平台
  本机记录与自动探测、删除前引用检查、连通性测试。
- **工具链**：JDK / Maven / Node / Gradle 注册与远程探测命令（Linux/macOS 走
  POSIX `export`、Windows 盘符路径走 `cmd set`），构建命令的环境变量前缀注入。
- **资源监控**：Linux（`/proc`）与 Windows（PowerShell/CIM）双协议采集，平台
  本机经 Java API 免 SSH 直接采集，指标历史、阈值告警规则。
- **Webhook 触发**：GitHub / Gitea / GitLab 的 push 与 tag 事件，分支匹配
  （精确 / 前缀通配），运行中冲突跳过。
- **通知**：可插拔 IM 渠道，专用有界线程池异步投递（下游卡死时丢弃通知而非
  反向拖垮部署）。
- **管理控制台**：环境、服务、角色与权限点（`/auth/info` 权限载荷是前端校验
  的唯一事实来源）、审计记录、滑块验证码、API Token（`dy_` 前缀）。
- **安全加固**：JWT 认证与 token 失效时间戳、BCrypt 口令哈希、启动期
  `InsecureDefaultsChecker` 拒绝占位机密启动、prod profile 强制环境变量无
  默认值、雪花 ID 的 Long 转字符串 JSON 序列化、命令拼装的严格字符集注入校验。
- **部署资产**：`deploy/docker-compose.yml`（server + web (nginx)；compose
  托管的 MySQL 可用但默认注释掉）、构建/部署脚本（`build.sh` / `build.ps1` /
  `deploy.sh`，env 文件结构见 `deploy/README.md`）、
  GitHub Actions CI（server Maven 测试 + web 构建 + vitest）。

### 内部预开源版本升级注意事项

- 代码注释全部为英文；文档双语（`README.md` / `README.zh-CN.md`）。
- API 基础路径为 `/api`（原 `/api/jenkins`）；数据库名为 `dockyard`
  （原 `gim_jenkins`）；环境变量前缀 `DOCKYARD_`。
- 如从内部预发布部署迁移，请轮换旧配置文件中出现过的所有机密
  （见 `docs/secret-rotation.md`）。
