# DockYard

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-17-orange.svg)](dockyard-server/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.x-brightgreen.svg)](dockyard-server/pom.xml)
[![Vue](https://img.shields.io/badge/Vue-3.x-42b883.svg)](dockyard-web/package.json)

**English** | [简体中文](README.zh-CN.md)

DockYard (码坞) is a lightweight, self-hosted deployment platform. It turns one
machine — Linux or Windows, with or without Docker — plus optional remote
targets into a complete CI/CD pipeline: git checkout, Maven build, image build
and direct SSH transfer (no registry required), container or host-process
deploy, with live streaming logs in the browser.

Built for teams that find full-featured CI/CD systems heavy to operate but
outgrow shell scripts and manual releases.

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
   nginx and proxy `/api` to `localhost:6703` (sample config in `deploy/nginx.conf`).

Prefer scripts? `deploy/build.sh` (or `build.ps1` on Windows) + `deploy/deploy.sh`
automate the Docker Compose path — see the [deployment guide](docs/deployment.md).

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
