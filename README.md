<div align="center">
  <img src="img/logo.svg" width="96" alt="DockYard logo">
</div>

<h1 align="center">DockYard</h1>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-blue.svg" alt="License: Apache 2.0"></a>
  <a href="dockyard-server/pom.xml"><img src="https://img.shields.io/badge/Java-17-orange.svg" alt="Java 17"></a>
  <a href="dockyard-server/pom.xml"><img src="https://img.shields.io/badge/Spring%20Boot-3.5.x-brightgreen.svg" alt="Spring Boot 3.5.x"></a>
  <a href="dockyard-web/package.json"><img src="https://img.shields.io/badge/Vue-3.x-42b883.svg" alt="Vue 3.x"></a>
</p>

<p align="center">
  <b>English</b> | <a href="README.zh-CN.md">简体中文</a>
</p>

DockYard (码坞) is a lightweight, self-hosted deployment platform. It turns one
machine — Linux or Windows, with or without Docker — plus optional remote
targets into a complete CI/CD pipeline: git checkout, Maven build, image build
and direct SSH transfer (no registry required), container or host-process
deploy, with live streaming logs in the browser.

Built for teams that find full-featured CI/CD systems heavy to operate but
outgrow shell scripts and manual releases.

## Screenshots

<table>
  <tr>
    <td width="50%" align="center">
      <img src="img/screenshot-dashboard.png" width="100%" alt="Dashboard"/><br/>
      <sub><b>Dashboard</b>: task stats, watched services and 7-day trends</sub>
    </td>
    <td width="50%" align="center">
      <img src="img/screenshot-pipeline.png" width="100%" alt="Visual pipeline orchestration"/><br/>
      <sub><b>Visual pipeline orchestration</b>: checkout, build, image, deploy and health check in one flow</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="img/screenshot-deploy-log.png" width="100%" alt="Live deploy log"/><br/>
      <sub><b>Live deploy log</b>: step timeline plus SSE live log stream</sub>
    </td>
    <td width="50%" align="center">
      <img src="img/screenshot-services.png" width="100%" alt="Service management"/><br/>
      <sub><b>Service management</b>: service cards with success rate and deploy counts</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="img/screenshot-servers.png" width="100%" alt="Server management"/><br/>
      <sub><b>Server management</b>: platform host and remote SSH servers in one place</sub>
    </td>
    <td width="50%" align="center">
      <img src="img/screenshot-toolchains.png" width="100%" alt="Build toolchains"/><br/>
      <sub><b>Build toolchains</b>: JDK / Maven registration with auto-probing</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="img/screenshot-roles.png" width="100%" alt="Roles and permissions"/><br/>
      <sub><b>Roles &amp; permissions</b>: built-in roles with fine-grained permission points</sub>
    </td>
    <td width="50%"></td>
  </tr>
</table>

## Features

- **Deploy pipeline**: git source checkout (JGit) → Maven build (in-container
  or host toolchain) → Docker image build and direct SSH image transfer →
  `docker run` / `docker compose` / host-process deploy steps.
- **Deploy tasks**: task queue with running-conflict protection, SSE live log
  streaming, persisted task logs, one-click rollback.
- **Server management**: SSH servers, encrypted credential storage (AES, `enc1:`
  prefix), built-in platform-host record with auto-detection, pre-delete
  reference checks, connectivity tests.
- **Toolchains**: JDK / Maven / Node / Gradle registration, remote probe
  commands (POSIX on Linux/macOS, `cmd` on Windows), env-prefix injection.
- **Resource monitoring**: Linux (`/proc`) and Windows (PowerShell/CIM)
  collection, platform host collects via Java APIs without SSH, metric history
  and threshold alert rules.
- **Webhook triggers**: GitHub / Gitea / GitLab push and tag events, branch
  matching (exact / prefix wildcard), running-conflict skip.
- **Notifications**: pluggable IM channels, async delivery on a dedicated
  bounded thread pool — a stuck downstream never fails a deploy.
- **Admin console**: environments, services, roles and permission points,
  audit records, slider captcha, API tokens (`dy_` prefix).

## DockYard vs Jenkins

Same container-delivery goal, two paths: **scripts & plugin assembly** vs a
**built-in closed loop**.

| Path | Steps |
|---|---|
| Jenkins | Write Jenkinsfile → pick & install plugins → debug Groovy scripts → maintain plugin upgrades |
| DockYard | Define service → orchestrate steps → approve & release |

| Dimension | Jenkins | DockYard |
|---|---|---|
| **Learning curve** | Groovy and Jenkinsfile syntax come first; writing and debugging pipelines is costly | Visual step orchestration plus form-based config: zero scripts, shipping on day one |
| **Capability assembly** | Thousands of plugins to choose and install; compatibility and upgrades are on you | Delivery capabilities built in as a closed loop: zero plugins, zero upgrade burden |
| **Pipeline definition** | Pipeline as Code is flexible but hard to read and maintain | Step templates and orchestration groups, WYSIWYG with reproducible snapshot runs |
| **Release approval** | Approval flows depend on third-party plugins or external systems | Built-in approval gates: risky releases approved first, batch approval supported |
| **Log observability** | Console logs only; container logs and resource monitoring must be self-built | SSE live task logs, container log following and resource monitoring in one place |
| **Rollback & recovery** | Rollback scripts hand-written; resume-from-failure implemented yourself | One-click rollback from the version timeline; automatic resume from failed steps |
| **Multi-environment** | Folders and parameters by convention, prone to environment drift | Managed environments, standardized variable injection, one-click promotion |
| **Credential security** | Credentials plugin storage; usage authorization relies on extra conventions | Encrypted vault with service-scoped references — no plaintext at rest |
| **Delivery metrics** | Efficiency stats depend on external plugins or self-built reports | Built-in DORA reports make delivery improvements evidence-based |
| **Interface experience** | Classic UI shows its age; Chinese and dark mode need extra plugins | Modern bilingual UI with dark mode, command palette and shortcuts |

> Note: the comparison reflects typical self-hosted Jenkins practice (scripted
> pipelines + plugin assembly). DockYard does not aim to cover general-purpose
> CI — complex compile-and-test matrices remain Jenkins’ specialty. DockYard
> focuses on the last mile of container delivery, making the most frequent
> release actions simple, convenient, controllable and measurable.

## Architecture

```
┌──────────────────────────────────────────────────────────────────┐
│  Browser (dockyard-web/ — Vue 3 + Vite + Arco Design)             │
│  REST /api/* + SSE /api/deploy/tasks/{id}/logs                   │
└───────────────▲──────────────────────────────▲───────────────────┘
                │ HTTP                         │ SSE
┌───────────────┴──────────────────────────────┴───────────────────┐
│  DockYard server (dockyard-server/ — Spring Boot 3, Java 17)      │
│  ├─ module/auth      login, captcha, users, roles, API tokens    │
│  ├─ module/server    SSH servers, platform host, credentials     │
│  ├─ module/service   deployable services (run/compose/host)      │
│  ├─ module/deploy    task engine, pipeline steps, logs, notify   │
│  ├─ module/toolchain JDK/Maven/Node/Gradle registry + probing    │
│  ├─ module/monitor   metrics collection, alerts                  │
│  ├─ module/webhook   GitHub/Gitea/GitLab push triggers           │
│  ├─ module/env       environment grouping                        │
│  ├─ ssh/             SSH executor, AES credential cipher         │
│  └─ config/          security, JSON, InsecureDefaultsChecker     │
└──────┬────────────────────┬─────────────────────┬───────────────┘
       │ JDBC               │ SSH / commands       │ git
┌──────▼──────┐   ┌─────────▼──────────┐   ┌───────▼───────┐
│   MySQL 8   │   │ Build & target     │   │  Git remote   │
│  (dockyard) │   │ machines (agentless│   │ (GitHub/Gitea │
│             │   │  — plain SSH)      │   │  /GitLab)     │
└─────────────┘   └────────────────────┘   └───────────────┘
```

The build machine and deploy targets are reached through plain SSH — no agent
to install. The platform host itself is a first-class record and collects its
own metrics via Java APIs.

## Quick start (Docker Compose)

```bash
git clone https://github.com/gogym/dockyard.git
cd dockyard
# 1. Prepare your own MySQL 8 and create the schema (database `dockyard`;
#    compose does NOT start a MySQL container — see deploy/docker-compose.yml)
mysql -u root -p < dockyard-server/sql/init.sql
cd deploy
# 2. Create .env (+ optional .env.prod overlay): every variable is documented
#    in deploy/README.md — fill every secret and point DOCKYARD_DATASOURCE_URL
#    at your MySQL (host.docker.internal:3306 reaches a host-installed MySQL
#    from inside the compose network)
docker compose up -d
```

Then open `http://localhost:8080` (nginx serves the web console and proxies
`/api` to the server) and log in with the admin account you configured in
`.env`.

Required environment variables (all mandatory, no defaults — documented in
[deploy/README.md](deploy/README.md)):

| Variable | Purpose |
|---|---|
| `DOCKYARD_DATASOURCE_URL` | JDBC URL of your own MySQL 8, e.g. `jdbc:mysql://host.docker.internal:3306/dockyard` |
| `DOCKYARD_DATASOURCE_USERNAME` / `DOCKYARD_DATASOURCE_PASSWORD` | DB credentials |
| `JWT_SECRET` | ≥ 32 random characters; rotate to invalidate all tokens |
| `DOCKYARD_JENKINS_LOGIN_USERNAME` / `DOCKYARD_JENKINS_LOGIN_PASSWORD` | fallback super-admin account |

The server refuses to start with placeholder secrets (`InsecureDefaultsChecker`)
and fails fast with a readable error when a variable is missing.

## Manual deployment

1. Build the server: `cd dockyard-server && mvn -DskipTests package`
2. Prepare MySQL: run `dockyard-server/sql/init.sql` (creates the `dockyard` database)
3. Run with the prod profile and the environment variables above:
   `java -jar target/dockyard-server-1.0.0.jar --spring.profiles.active=prod`
4. Build the web console: `cd dockyard-web && npm run build`, serve `dockyard-web/dist` with
   nginx and proxy `/api` to `localhost:6703` (sample config in `deploy/dockyard-web/nginx.conf`).

Prefer scripts? `deploy/build-and-push.sh` + `deploy/build-and-push-frontend.sh`
(`.ps1` twins on Windows) build & push images, then `deploy/deploy-from-registry.sh`
pulls and runs them on the server — see the [deployment guide](docs/deployment.md).

## Security design

- Passwords are BCrypt-hashed (the client sends a SHA-256 digest, never the
  plaintext); JWT tokens carry an invalidation timestamp; API tokens use a
  `dy_` prefix and are verified independently of the console session.
- Credentials are AES-encrypted at rest (`enc1:` prefix) and are never returned
  by list/detail APIs (masked only).
- Command construction validates charsets at execution time — variable names,
  tags, and JVM opts are rejected before they can splice into a shell command,
  even for values stored before validation was tightened.
- Long IDs beyond the JavaScript safe-integer range are serialized as strings.
- The anonymous path list is minimal; `/actuator/health` exposes status only.
- See `docs/secret-rotation.md` for operational secret-rotation guidance.

## Tech stack

| Layer | Stack |
|---|---|
| Server | Java 17, Spring Boot 3.5, MyBatis-Plus, JGit, JSch, jjwt, Springdoc |
| Web | Vue 3, Vite, Arco Design Vue, Pinia, Vitest |
| Storage | MySQL 8 |

## Documentation

- [README (简体中文)](README.zh-CN.md)
- [Deployment guide](docs/deployment.md)
- [Deployment quick reference](deploy/README.md)
- [API docs](docs/api.md) (springdoc OpenAPI, enabled in the dev profile)
- [Secret rotation](docs/secret-rotation.md)
- [Architecture](docs/architecture.md)
- [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [License](LICENSE)

## License

Licensed under the [Apache License 2.0](LICENSE).
