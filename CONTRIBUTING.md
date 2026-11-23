# Contributing to DockYard

**English** | [简体中文](CONTRIBUTING.zh-CN.md)

Thanks for your interest in contributing! This document covers the basics for
getting a development environment running and the conventions the codebase
follows.

## Development requirements

| Component | Version | Notes |
|---|---|---|
| JDK | 17+ | server build and runtime |
| Maven (or mvnd) | 3.9+ | `mvn` works everywhere; `mvnd` is faster |
| Node.js | 22+ | web build and tests (@babel/core 8.x requires ^22.18.0) |
| MySQL | 8.0+ | schema in `dockyard-server/sql/init.sql` |
| Docker | 24+ | deploy targets and the compose stack |

## Getting started

```bash
# Server
cd dockyard-server
mvn test                     # unit tests
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# Web
cd dockyard-web
npm install
npm run dev                  # vite dev server, proxies /api to localhost:6703
npm run build && npx vitest run
```

The dev profile (`application-dev.yml`) points at `localhost` with
environment-variable placeholders. Fill them in your shell or run the compose
stack in `deploy/`.

## Code conventions

- **Comments and identifiers are English.** Java/TS/Vue comments, javadoc,
  log messages, and user-facing exception messages are written in English;
  docs live bilingually (`README.md` / `README.zh-CN.md`).
- **Files are UTF-8 without BOM.**
- **No secrets in the repo.** Configuration files use environment-variable
  placeholders only. The startup checker (`InsecureDefaultsChecker`) and CI
  scans guard this; never "temporarily" commit a real host, password, or key.
- **Tests are mandatory** for behavior changes. Server tests use JUnit 5 +
  Mockito (pure unit tests, no Spring context unless a slice is genuinely
  needed); web tests use Vitest + Vue Test Utils.
- **Assert the exact message contract.** When a test asserts an exception or
  log message, keep the assertion in sync with the producing code — messages
  are part of the operational surface (grep-ability matters during incidents).

## Pull requests

1. Fork and create a feature branch from `main`.
2. Make the change; add/adjust tests.
3. Run the full verification locally:
   - `mvn test` (server) — all green
   - `npm run build` + `npx vitest run` (web) — all green
4. Keep PRs focused; one logical change per PR.
5. Describe the *why* in the PR body, not just the *what*.

CI runs the same checks on every push and PR.

## Reporting security issues

Do not open a public issue for security vulnerabilities. See
`docs/secret-rotation.md` for operational guidance and contact the
maintainers privately.

## License

By contributing you agree that your contributions are licensed under the
Apache License 2.0 (see `LICENSE`).
