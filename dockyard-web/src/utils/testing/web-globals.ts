/**
 * 单元测试的浏览器全局打桩（vitest setupFiles，仅测试链路引用，不进业务代码）。
 *
 * 为什么测试环境是 node 而不是 jsdom：用例只测纯逻辑（hooks / composables / 拦截器），
 * 没有 DOM 需求。而 jsdom 环境会把 window、Blob、atob 注入 globalThis，Vite 3 的
 * inline-worker 引导代码随即改走浏览器分支，用 jsdom 严格版 atob 去解 base64url 载荷，
 * 直接抛 InvalidCharacterError——任何 import 'vue' / 'pinia' / 'vue-router' 的用例
 * 都会在加载阶段失败。
 *
 * 这里只补被测代码真正依赖的三个全局，并且只在缺失时定义，避免覆盖用例自己
 * 打桩的 localStorage（拦截器用例需要完整控制 token 存储与跳转）。
 */
class MemoryStorage {
  private map = new Map<string, string>();

  getItem(key: string): string | null {
    return this.map.has(key) ? (this.map.get(key) as string) : null;
  }

  setItem(key: string, value: string): void {
    this.map.set(key, String(value));
  }

  removeItem(key: string): void {
    this.map.delete(key);
  }

  clear(): void {
    this.map.clear();
  }
}

const g = globalThis as any;

if (!g.localStorage) {
  g.localStorage = new MemoryStorage();
}
if (!g.sessionStorage) {
  g.sessionStorage = new MemoryStorage();
}
// 只在完全没有 window 时给一个最小 window：form-draft 用 window.setTimeout 防抖，
// 拦截器用例则自己打桩带 location 的 window，故此处不覆盖已有值
if (!g.window) {
  g.window = {
    // 每次调用现取 globalThis 上的定时器，保证 vi.useFakeTimers() 之后仍走假实现
    setTimeout: (fn: (...args: any[]) => void, ms?: number, ...args: any[]) =>
      (globalThis.setTimeout as any)(fn, ms, ...args),
    clearTimeout: (id?: unknown) => (globalThis.clearTimeout as any)(id),
    // vue / @intlify 的 dev 分支以 typeof window.performance 判定是否打计时点
    performance: g.performance,
  };
}
