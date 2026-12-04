# DockYard Web

Web console of [DockYard](https://github.com/gogym/dockyard) (码坞) — a DevOps deployment
platform that turns git checkout, source build, image build/push, container deploy,
health check and rollback into visual, approvable, replayable pipelines.

## Tech stack

- Vue 3 + TypeScript + Vite
- Arco Design Vue
- Pinia / vue-router / vue-i18n (zh-CN & en-US) / echarts
- Vitest (unit) + Playwright (e2e, optional)

## Getting started

```bash
yarn install
yarn dev        # dev server, /api proxied to http://localhost:6703
yarn build      # production build into dist/
yarn test       # vitest unit tests
yarn lint       # eslint
```

## Toolchain notes (hard-won lessons)

- Use **yarn** (the repo only has `yarn.lock`); `npm install` creates a second lockfile
  and the two resolution results diverge. Node `>=18` per `package.json` `engines`.
- Do not remove `resolutions.vite = ^3.2.5`: vitest declares vite `^3.1.0 || ^4 || ^5` and
  yarn 1 does not deduplicate OR ranges — without the resolution, a second vite 5 lands in
  `node_modules/vitest/node_modules` and tests/build run on two different toolchains.
- Vitest runs in the **node environment** (`vitest.config.ts`); `localStorage` /
  `sessionStorage` / `window` timers are stubbed by `src/utils/testing/web-globals.ts`.
  Do not switch back to jsdom: jsdom injects its own `window`/`Blob`/strict `atob` into
  `globalThis`, pushing Vite's transform onto the browser branch, and any spec importing
  `vue` / `pinia` / `vue-router` throws `InvalidCharacterError` at load time.
- `scripts.postinstall` creates an empty `.tokens.less` for `@arco-plugins/vite-vue`;
  the less build fails without it. Safe to drop once that plugin is replaced.

## Configuration

Environment files (`.env.development` / `.env.production` / `.env.preview`):

| Variable | Default | Description |
| --- | --- | --- |
| `VITE_APP_NAME` | `DockYard` | Brand name shown in the document title |
| `VITE_APP_DESCRIPTION` | `DockYard DevOps 部署管理平台` | Brand description |
| `VITE_API_BASE_URL` | `/api` | Same-origin API prefix; in dev it is proxied to the backend, in production nginx (`deploy/dockyard-web/nginx.conf`) forwards `/api/` to the backend service |

## Deployment

`deploy/dockyard-web/Dockerfile` builds a static bundle served by nginx;
`deploy/dockyard-web/nginx.conf` proxies `/api/` to the backend (with SSE-friendly
buffering disabled). See the repository root `deploy/` folder for the full
docker-compose setup.

## License

Apache-2.0
