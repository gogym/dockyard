# Changelog

**English** | [简体中文](CHANGELOG.zh-CN.md)

All notable changes to DockYard are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-11

First open-source release. DockYard is a lightweight, self-hosted deployment
platform that turns one Linux/Windows machine (plus optional remote targets)
into a full CI/CD pipeline: source checkout, build, image transfer, and
container-based deployment, with live logs in the browser.

### Added

- **Deploy pipeline**: git source checkout (JGit), Maven build (in-container or
  host toolchain), Docker image build and direct SSH image transfer (no registry
  required), `docker run` / `docker compose` deploy steps, host-process deploy.
- **Deploy tasks**: task queue with running-conflict protection, SSE live log
  streaming, persisted task logs, one-click rollback (previous tag re-deploy).
- **Server management**: SSH servers with encrypted credential storage (AES,
  `enc1:` prefix), built-in platform-host record with auto-detection, pre-delete
  reference checks, connectivity tests.
- **Toolchains**: JDK / Maven / Node / Gradle registration with remote probe
  commands (POSIX `export` on Linux/macOS, `cmd set` on Windows drive-letter
  paths), env-prefix injection into build commands.
- **Resource monitoring**: Linux (`/proc`) and Windows (PowerShell/CIM) dual
  protocol collection, platform host collects via Java APIs without SSH,
  metric history, threshold alert rules.
- **Webhook triggers**: GitHub / Gitea / GitLab push and tag events, branch
  matching (exact / prefix wildcard), running-conflict skip.
- **Notifications**: pluggable IM channels, async delivery on a dedicated
  bounded thread pool (drops instead of blocking deploys on a stuck downstream).
- **Admin console**: environments, services, roles and permission points
  (the `/auth/info` permissions payload is the single source of truth for
  front-end checks), audit records, slider captcha, API tokens (`dy_` prefix).
- **Security hardening**: JWT auth with token invalidation timestamps, BCrypt
  password hashing, startup `InsecureDefaultsChecker` that refuses boot with
  placeholder secrets, mandatory environment variables with no defaults in the
  production profile, Long-to-string JSON serialization for snowflake IDs,
  command construction with strict charset validation against injection.
- **Deployment assets**: `deploy/docker-compose.yml` (server + web (nginx); a
  compose-managed MySQL is available but commented out by default), build /
  deploy scripts (`build.sh` / `build.ps1` / `deploy.sh`) with the env-file
  structure documented in `deploy/README.md`, GitHub Actions CI for
  server (Maven test) and web (build + vitest).

### Notes for upgraders from internal pre-open-source builds

- All code comments are English; docs are bilingual (`README.md` /
  `README.zh-CN.md`).
- The API base path is `/api` (was `/api/jenkins`); the database is `dockyard`
  (was `gim_jenkins`); env vars are prefixed `DOCKYARD_`.
- If you migrate from a pre-release internal deployment, rotate every secret
  that ever existed in old config files (see `docs/secret-rotation.md`).
