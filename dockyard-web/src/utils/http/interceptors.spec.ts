// @vitest-environment node
/**
 * HTTP 拦截器用例。
 * 使用 node 环境手工打桩 window/localStorage，完整控制跳转目标，
 * 避免在 jsdom 中对不可伪造的 location 赋值产生噪音。
 * 每个用例通过 resetModules 重新加载模块，隔离 redirectingToLogin 模块级状态。
 */
import type { AxiosInstance } from 'axios';
import { beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

const storeMock = { logoutCallBack: vi.fn() };

vi.mock('@/store', () => ({
  useUserStore: () => storeMock,
}));
vi.mock('@arco-design/web-vue', () => ({
  Message: {
    error: vi.fn(),
    success: vi.fn(),
    warning: vi.fn(),
    info: vi.fn(),
  },
}));

interface Captured {
  req?: (config: any) => any;
  resOk?: (response: any) => any;
  resErr?: (error: any) => any;
}

function captureHandlers(): { captured: Captured; instance: AxiosInstance } {
  const captured: Captured = {};
  const instance = {
    interceptors: {
      request: {
        use: (ok: any, err?: any) => {
          captured.req = ok;
          return ok;
        },
      },
      response: {
        use: (ok: any, err?: any) => {
          captured.resOk = ok;
          captured.resErr = err;
          return ok;
        },
      },
    },
  } as unknown as AxiosInstance;
  return { captured, instance };
}

let storageData: Record<string, string>;

beforeEach(() => {
  vi.resetModules();
  vi.clearAllMocks();
  storageData = { token: 'jwt-token', token_expire_in: '86400' };
  vi.stubGlobal('localStorage', {
    getItem: (key: string) => (key in storageData ? storageData[key] : null),
    setItem: (key: string, value: string) => {
      storageData[key] = String(value);
    },
    removeItem: (key: string) => {
      delete storageData[key];
    },
    clear: () => {
      storageData = {};
    },
  });
  // stubGlobal 之后不再重复替换 window，改为首次打桩后就地重建 location，
  // 避免前一个用例的跳转状态泄漏
  const existing = (globalThis as any).window;
  const freshLocation = { pathname: '/', href: '' };
  if (existing && existing.__isStub) {
    existing.location = freshLocation;
  } else {
    // performance：@intlify/core-base 在非生产构建且检测到 window 时会打 devtools 计时点，
    // 拦截器文案改走 i18n 后本用例需要真实解析消息，缺 performance 会直接抛错
    vi.stubGlobal('window', {
      __isStub: true,
      location: freshLocation,
      performance: { now: () => 0, mark: () => {}, measure: () => {} },
    });
  }
});

async function loadModule() {
  return import('./interceptors');
}

async function loadArco() {
  const mod = await import('@arco-design/web-vue');
  return (mod as any).Message;
}

const bizResponse = (code: string, msg: string, customConfig?: any) => ({
  data: { code, msg, data: null },
  config: { url: '/api/test', ...customConfig },
});

describe('setupResponseInterceptor 业务分支', () => {
  it('code=200 透传业务数据', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const response = bizResponse('200', 'ok');
    expect(captured.resOk!(response)).toBe(response.data);
  });

  it('Blob 响应（文件下载）直接透传', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const blob = new Blob(['x']);
    const response = { data: blob, config: {} };
    expect(captured.resOk!(response)).toBe(response);
  });

  it('业务 401：清除 token、回调登出并整页跳转 /login', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    await expect(
      captured.resOk!(bizResponse('401', '登录已过期'))
    ).rejects.toMatchObject({
      code: '401',
    });
    expect(storageData.token).toBeUndefined();
    expect(storageData.token_expire_in).toBeUndefined();
    expect(storeMock.logoutCallBack).toHaveBeenCalledTimes(1);
    // 401 硬跳转携带 redirect 回跳参数（打桩 location 为 pathname=/ 无 search）
    expect(window.location.href).toBe('/login?redirect=%2F');
  });

  it('登录页自身请求 401 时不重复跳转', async () => {
    window.location.pathname = '/login';
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    await expect(
      captured.resOk!(bizResponse('401', '登录已过期'))
    ).rejects.toBeTruthy();
    expect(window.location.href).toBe('');
  });

  it('业务 403（权限不足）：仅提示错误，不清登录态不跳转', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(
      captured.resOk!(bizResponse('403', '权限不足，无法执行该操作'))
    ).rejects.toMatchObject({
      code: '403',
    });
    expect(storageData.token).toBe('jwt-token');
    expect(window.location.href).toBe('');
    expect(Message.error).toHaveBeenCalledWith(
      expect.objectContaining({ content: '权限不足，无法执行该操作' })
    );
  });

  it('登录安全验证（code=4008）不弹全局错误', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(
      captured.resOk!(bizResponse('4008', 'need captcha'))
    ).rejects.toBeTruthy();
    expect(Message.error).not.toHaveBeenCalled();
  });

  it('showError=false 时静默拒绝', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(
      captured.resOk!(
        bizResponse('500', 'boom', { customConfig: { showError: false } })
      )
    ).rejects.toBeTruthy();
    expect(Message.error).not.toHaveBeenCalled();
  });
});

describe('setupResponseInterceptor HTTP 分支', () => {
  it('HTTP 401：清除登录态并跳转，不弹全局错误', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(
      captured.resErr!({
        response: { status: 401, data: { msg: '登录已过期，请重新登录' } },
      })
    ).rejects.toBeTruthy();
    expect(storageData.token).toBeUndefined();
    expect(window.location.href).toBe('/login?redirect=%2F');
    expect(Message.error).not.toHaveBeenCalled();
  });

  it('HTTP 403：优先展示后端 msg 且不跳转', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(
      captured.resErr!({ response: { status: 403, data: { msg: '权限不足' } } })
    ).rejects.toBeTruthy();
    expect(Message.error).toHaveBeenCalledWith(
      expect.objectContaining({ content: '权限不足' })
    );
    expect(window.location.href).toBe('');
    expect(storageData.token).toBe('jwt-token');
  });

  it('HTTP 403 无后端 msg 时使用默认文案', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(
      captured.resErr!({ response: { status: 403, data: {} } })
    ).rejects.toBeTruthy();
    expect(Message.error).toHaveBeenCalledWith(
      expect.objectContaining({ content: '拒绝访问' })
    );
  });

  it('请求发出但无响应：网络错误提示', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    const Message = await loadArco();
    await expect(captured.resErr!({ request: {} })).rejects.toBeTruthy();
    expect(Message.error).toHaveBeenCalledWith(
      expect.objectContaining({ content: '网络错误，请检查网络连接' })
    );
  });

  it('非 2xx 带 Result 信封（兜底 500 + traceId）归一化为 ResponseError，页面可按 code 分支', async () => {
    const { setupResponseInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupResponseInterceptor(instance);
    await expect(
      captured.resErr!({
        response: {
          status: 500,
          data: {
            code: '51999',
            msg: '系统内部错误，请稍后重试或联系管理员（追踪号：abc123）',
            data: { traceId: 'abc123' },
          },
        },
        config: {},
      })
    ).rejects.toMatchObject({
      name: 'ResponseError',
      code: '51999',
      message: expect.stringContaining('追踪号'),
      data: { traceId: 'abc123' },
    });
  });
});

describe('setupRequestInterceptor', () => {
  it('携带 token 且大数转字符串', async () => {
    const { setupRequestInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupRequestInterceptor(instance);
    const config = { headers: {}, data: { id: 2 ** 54, count: 5 } };
    const result = await captured.req!(config);
    expect(result.headers.Authorization).toBe('Bearer jwt-token');
    expect(result.data.id).toBe('18014398509481984');
    expect(result.data.count).toBe(5);
  });

  it('FormData 删除 Content-Type 且不做大数序列化', async () => {
    const { setupRequestInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupRequestInterceptor(instance);
    const form = new FormData();
    form.append('file', 'x');
    const config = {
      headers: { 'Content-Type': 'application/json' },
      data: form,
    };
    const result = await captured.req!(config);
    expect(result.headers['Content-Type']).toBeUndefined();
    expect(result.data).toBe(form);
  });

  it('无 token 时不携带 Authorization', async () => {
    delete storageData.token;
    const { setupRequestInterceptor } = await loadModule();
    const { captured, instance } = captureHandlers();
    setupRequestInterceptor(instance);
    const config = { headers: {}, data: null };
    const result = await captured.req!(config);
    expect(result.headers.Authorization).toBeUndefined();
  });
});
