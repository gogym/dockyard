import { defineConfig } from '@playwright/test';

/**
 * E2E 冒烟配置
 * - 默认指向本地 dev server（npm run dev，5173）
 * - 后端地址由 dev server 代理，无需单独配置
 * - 登录依赖后端开启 dockyard.jenkins.captcha-disabled=true（跳过滑块验证码），
 *   未开启时登录相关用例自动 skip 并提示
 */
const baseURL = process.env.E2E_BASE_URL || 'http://localhost:5173';

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  retries: process.env.CI ? 1 : 0,
  reporter: [['list']],
  use: {
    baseURL,
    locale: 'zh-CN',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
});
