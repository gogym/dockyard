# API Guide / API 文档

**English** | [简体中文](#简体中文)

---

## English

### Authentication

| Method | Header | Scope |
|---|---|---|
| Console session | `Authorization: Bearer <jwt>` | admin-console endpoints, issued by `POST /api/auth/login` |
| Machine / automation | `Authorization: Bearer dy_<token>` | endpoints explicitly opened for machines (e.g. deploy trigger, task log pull); tokens are managed in the console (`/api/auth/token`) |

Anonymous paths are minimal: login, captcha, health probe (`/actuator/health`,
status only), and Springdoc when explicitly enabled.

### Envelope and error codes

Every JSON response is wrapped:

```json
{ "code": 200, "msg": "ok", "data": { ... } }
```

Business failures carry a five-digit code (never branch on `msg` text):

| Segment | Codes | Meaning |
|---|---|---|
| Validation | `510xx` | `@Valid` failures, bad request body (`51000`, `data.errors` has field errors) |
| Deploy execution | `511xx` | `51101` deploy conflict (a task is already running for the service), `51102` state machine, `51103` remote command failed, `51104` credentials/unreachable |
| Resources | `512xx` | `51201` not found |
| Auth (explicit) | `513xx` | `51301` permission denied, `51302` not logged in |
| Fallback | `51999` | generic system error; response carries only a message + `traceId`, never the raw exception |

Common HTTP-layer codes stay standard: `200` success, `401` no/expired session
(interceptor), `403` permission denied (interceptor), `500` uncaught server
error.

### Endpoint groups

| Prefix | Controller | Area |
|---|---|---|
| `/api/auth` | AuthController | login/captcha/logout + user info |
| `/api/auth/token` | ApiTokenController | machine API tokens (`dy_`) |
| `/api/user`, `/api/role` | DeployUserController, DeployRoleController | accounts and permission points |
| `/api/server` | DeployServerController | SSH servers + platform host |
| `/api/credential` | CredentialController | shared credential center |
| `/api/service` | DeployServiceController | deployable services |
| `/api/env` | EnvController | environment grouping |
| `/api/deploy` | DeployTaskController | deploy tasks, pipeline trigger, **SSE live logs** (`/api/deploy/tasks/{id}/logs`), rollback |
| `/api/toolchain` | ToolchainController | toolchain registry + remote probe |
| `/api/monitor` | MonitorController | realtime + history metrics |
| `/api/alert` | AlertController | threshold alert rules |
| `/api/notify/channel` | NotifyChannelController | IM notification channels |
| `/api/webhook`* | TriggerController | machine-facing webhook trigger |
| `/api/audit` | AuditController | audit records |
| `/api/repo`, `/api/group`, `/api/config`, `/api/patrol`, `/api/report` | … | repositories, groups, import/export, patrols, reports |

### OpenAPI

springdoc is disabled by default (the endpoints and parameter shapes would be
anonymous). Enable it in dev only:

```yaml
springdoc:
  api-docs:
    enabled: true
  swagger-ui:
    enabled: true
```

Then export: `curl http://localhost:6703/v3/api-docs -o openapi.json`.

---

## 简体中文

### 认证方式

| 方式 | 请求头 | 适用范围 |
|---|---|---|
| 控制台会话 | `Authorization: Bearer <jwt>` | 管理端点，由 `POST /api/auth/login` 签发 |
| 机器 / 自动化 | `Authorization: Bearer dy_<token>` | 明确对机器开放的端点（如部署触发、任务日志拉取）；token 在控制台管理（`/api/auth/token`） |

匿名路径最小化：登录、验证码、健康探针（`/actuator/health`，仅状态）、以及
显式开启时的 springdoc。

### 响应包与错误码

所有 JSON 响应统一包装：

```json
{ "code": 200, "msg": "ok", "data": { ... } }
```

业务失败携带五位数字码（前端按 code 分支，绝不匹配 msg 文本）：

| 段 | 码 | 含义 |
|---|---|---|
| 校验 | `510xx` | `@Valid` 失败、请求体错误（`51000`，`data.errors` 携带字段级错误） |
| 部署执行 | `511xx` | `51101` 部署冲突（该服务已有任务在跑）、`51102` 状态机不允许、`51103` 远端命令失败、`51104` 凭据无效/目标不可达 |
| 资源 | `512xx` | `51201` 资源不存在 |
| 认证（业务显式抛出） | `513xx` | `51301` 权限不足、`51302` 未登录/会话过期 |
| 兜底 | `51999` | 通用系统错误；响应只带 message + `traceId`，绝不带原始异常 |

HTTP 层常用码保持标准：`200` 成功、`401` 未登录/过期（拦截器）、`403` 无权限
（拦截器）、`500` 未捕获服务端错误。

### 端点分组

| 前缀 | 控制器 | 领域 |
|---|---|---|
| `/api/auth` | AuthController | 登录/验证码/登出 + 用户信息 |
| `/api/auth/token` | ApiTokenController | 机器 API Token（`dy_`） |
| `/api/user`、`/api/role` | DeployUserController、DeployRoleController | 账号与权限点 |
| `/api/server` | DeployServerController | SSH 服务器 + 平台本机 |
| `/api/credential` | CredentialController | 共享凭据中心 |
| `/api/service` | DeployServiceController | 可部署服务 |
| `/api/env` | EnvController | 环境分组 |
| `/api/deploy` | DeployTaskController | 部署任务、流水线触发、**SSE 实时日志**（`/api/deploy/tasks/{id}/logs`）、回滚 |
| `/api/toolchain` | ToolchainController | 工具链注册 + 远程探测 |
| `/api/monitor` | MonitorController | 实时 + 历史指标 |
| `/api/alert` | AlertController | 阈值告警规则 |
| `/api/notify/channel` | NotifyChannelController | IM 通知渠道 |
| `/api/webhook`* | TriggerController | 面向机器的 webhook 触发 |
| `/api/audit` | AuditController | 审计记录 |
| `/api/repo`、`/api/group`、`/api/config`、`/api/patrol`、`/api/report` | … | 仓库、分组、导入导出、巡检、报表 |

### OpenAPI

springdoc 默认关闭（否则端点与参数结构会对匿名暴露）。仅在 dev 下开启：

```yaml
springdoc:
  api-docs:
    enabled: true
  swagger-ui:
    enabled: true
```

导出：`curl http://localhost:6703/v3/api-docs -o openapi.json`。
