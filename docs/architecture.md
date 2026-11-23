# Architecture / 架构说明

**English** | [简体中文](#简体中文)

---

## English

### Module layout

```
dockyard-server/src/main/java/com/dockyard/server/
├── DockyardApplication       # @SpringBootApplication, scans com.dockyard
├── config/                   # security config, Jackson, properties, InsecureDefaultsChecker
├── web/                      # REST controllers + global exception handler
├── ssh/                      # SshExecutor, SshCommandRunner, CredentialCipher (AES enc1:), recording runners (tests)
├── repository/entity/        # MyBatis-Plus entities (t_deploy_* tables)
├── dto/                      # req / resp / base DTOs
└── module/
    ├── auth/                 # login, slider captcha, users, roles/permissions, API tokens
    ├── server/               # SSH servers + built-in platform host (is_local=1)
    ├── service/              # deployable services (docker_run / docker_compose / host process)
    ├── env/                  # environment grouping
    ├── deploy/               # task engine, pipeline steps, logs, preflight, notify
    ├── toolchain/            # JDK/Maven/Node/Gradle registry, probing, env-prefix
    ├── monitor/              # metrics collection, alert rules
    ├── webhook/              # payload parsing + trigger service
    ├── credential/           # shared credential center
    └── trigger/              # trigger audit
```

### Deploy pipeline

A deploy task executes a fixed step chain (each step is a class under
`module/deploy/step`, orchestrated by `DeployTaskEngine`):

1. **source checkout** — JGit clone/pull into a workspace dir on the build
   machine (via SSH).
2. **build** — Maven build, in a container (image + toolchain env injected)
   or with a host-registered toolchain (`export`/`set` env prefix).
3. **image build / transfer** — build a Docker image; the image is tarred and
   streamed over SSH (with progress tracking and stall detection) so a
   registry is optional.
4. **deploy** — `docker run`, `docker compose` (env file + tag export), or a
   host-process restart script.
5. **verify / notify** — post-checks and async IM notifications.

Every step writes lines into a `TaskLogSink` (persisted to `t_deploy_task_log`)
which also fans out to the SSE stream. A stalled or failing step aborts the
task and marks it failed; rollback re-deploys the previous tag.

### Concurrency model

- One task per service at a time (running-conflict guard in
  `DeployTaskManager.createAutoTask` returning null).
- Step commands run on SSH channels; a watchdog kills dead links
  (transfer stall detection).
- Notifications run on a dedicated bounded thread pool (`deploy-notify-*`),
  dropping excess events instead of blocking the engine.

### Security chain

- Console session: JWT (SHA-256 password digest + BCrypt verification; tokens
  invalidated by `token_invalid_before` timestamps).
- Machine access: API tokens (`dy_` prefix) verified independently.
- SSH credentials: AES-GCM at rest (`enc1:` ciphertext prefix), master key from
  `dockyard.jenkins.cred-key`; plaintext exists only in the executing JVM.
- Startup gate: `InsecureDefaultsChecker` refuses to boot with placeholder
  secrets in the active profile.
- Execution gate: charset validation of every interpolated value (names,
  tags, JVM opts, env keys) before it can enter a shell command.

---

## 简体中文

### 模块布局

```
dockyard-server/src/main/java/com/dockyard/server/
├── DockyardApplication       # @SpringBootApplication，扫描 com.dockyard
├── config/                   # 安全配置、Jackson、属性类、InsecureDefaultsChecker
├── web/                      # REST 控制器 + 全局异常处理
├── ssh/                      # SshExecutor、SshCommandRunner、CredentialCipher（AES enc1:）、录制型 runner（测试用）
├── repository/entity/        # MyBatis-Plus 实体（t_deploy_* 表）
├── dto/                      # req / resp / base DTO
└── module/
    ├── auth/                 # 登录、滑块验证码、用户、角色权限、API Token
    ├── server/               # SSH 服务器 + 内置平台本机（is_local=1）
    ├── service/              # 可部署服务（docker_run / docker_compose / 主机进程）
    ├── env/                  # 环境分组
    ├── deploy/               # 任务引擎、流水线步骤、日志、预检、通知
    ├── toolchain/            # JDK/Maven/Node/Gradle 注册、探测、环境变量前缀
    ├── monitor/              # 指标采集、告警规则
    ├── webhook/              # payload 解析 + 触发服务
    ├── credential/           # 共享凭据中心
    └── trigger/              # 触发审计
```

### 部署流水线

一个部署任务按固定步骤链执行（每步是 `module/deploy/step` 下的一个类，
由 `DeployTaskEngine` 编排）：

1. **源码拉取** —— JGit clone/pull 到构建机的工作区目录（经 SSH）。
2. **构建** —— Maven 构建：容器内（注入镜像与工具链环境）或使用主机注册
   工具链（`export`/`set` 环境前缀）。
3. **镜像构建 / 直传** —— 构建 Docker 镜像；镜像打 tar 后经 SSH 流式传输
   （带进度跟踪与停滞检测），镜像仓库因此成为可选项。
4. **部署** —— `docker run`、`docker compose`（.env 文件 + tag 导出）或
   主机进程重启脚本。
5. **校验 / 通知** —— 后置检查与异步 IM 通知。

每一步把输出行写入 `TaskLogSink`（持久化到 `t_deploy_task_log`），同时扇出
到 SSE 流。步骤失败或停滞即中止任务并标记失败；回滚即用上一个 tag 重新部署。

### 并发模型

- 同一服务同时只允许一个任务（`DeployTaskManager.createAutoTask` 的运行中
  冲突守卫，冲突时返回 null）。
- 步骤命令跑在 SSH 通道上；看护逻辑会杀死死链（传输停滞检测）。
- 通知运行在专用有界线程池（`deploy-notify-*`），超量事件直接丢弃而不阻塞
  引擎。

### 安全链路

- 控制台会话：JWT（SHA-256 口令摘要 + BCrypt 校验；token 以
  `token_invalid_before` 时间戳整体失效）。
- 机器访问：API Token（`dy_` 前缀），独立于控制台会话验证。
- SSH 凭据：静态 AES-GCM 加密（`enc1:` 密文前缀），主密钥来自
  `dockyard.jenkins.cred-key`；明文只存在于执行中的 JVM 内存。
- 启动闸门：`InsecureDefaultsChecker` 发现当前 profile 使用占位机密即拒绝启动。
- 执行闸门：所有插值（名称、tag、JVM 参数、环境变量名）进入 shell 命令前
  做字符集校验。
