import axios from 'axios';
import type {
  AxiosInstance,
  AxiosResponse,
  InternalAxiosRequestConfig,
} from 'axios';
import { Message } from '@arco-design/web-vue';
import i18n from '@/locale';
import { useUserStore } from '@/store';
import { getToken, clearToken } from '@/utils/auth';
import type { HttpResponse, RequestConfig } from './types';
import { BusinessCode, HttpStatus, ResponseError } from './types';

/** 全局错误提示展示时长（毫秒） */
const ERROR_MESSAGE_DURATION = 5 * 1000;

/**
 * 拦截器不在组件里，拿不到 useI18n()，只能直接读全局实例。
 * 每次调用即时取值，语言切换后下一条提示即用新语言
 */
function tt(key: string, named?: Record<string, unknown>): string {
  return String(named ? i18n.global.t(key, named) : i18n.global.t(key));
}

/**
 * JSON 序列化器：处理大数精度丢失问题
 * 将超过安全范围的数字转换为字符串
 */
function serializeBigint(obj: any): any {
  if (obj === null || obj === undefined) {
    return obj;
  }

  if (typeof obj === 'number') {
    // 如果数字超过安全整数范围，转换为字符串
    if (!Number.isSafeInteger(obj)) {
      return String(obj);
    }
    return obj;
  }

  if (typeof obj === 'object') {
    if (Array.isArray(obj)) {
      return obj.map((item) => serializeBigint(item));
    }

    const result: any = {};
    for (const key in obj) {
      if (Object.prototype.hasOwnProperty.call(obj, key)) {
        result[key] = serializeBigint(obj[key]);
      }
    }
    return result;
  }

  return obj;
}

/**
 * requestKey 在途请求表：同 key 新请求发起时取消上一条在途请求（走 axios 原生 signal）。
 * 表大小 = 应用内不同 requestKey 数量（有限），settle 后残留条目 abort 为 no-op，无需清理
 */
const inflightByKey = new Map<string, AbortController>();

/**
 * showError:false 静默请求的 HTTP 层错误聚合提示：
 * 轮询场景后端故障时每 5s 一条 toast 会形成错误风暴，冷却窗口内只聚合提示一条
 */
const SUPPRESSED_TOAST_COOLDOWN_MS = 30 * 1000;
let lastSuppressedToastAt = 0;
function notifySuppressedError() {
  const now = Date.now();
  if (now - lastSuppressedToastAt < SUPPRESSED_TOAST_COOLDOWN_MS) {
    return;
  }
  lastSuppressedToastAt = now;
  Message.warning({
    content: tt('http.retryNotice'),
    duration: ERROR_MESSAGE_DURATION,
  });
}

/**
 * 设置请求拦截器
 */
export function setupRequestInterceptor(instance: AxiosInstance) {
  instance.interceptors.request.use(
    (config: InternalAxiosRequestConfig) => {
      // 每个请求携带 token
      const token = getToken();
      if (token) {
        config.headers.Authorization = `Bearer ${token}`;
      }

      // FormData 必须去掉实例默认的 application/json：
      // axios 1.x 的 transformRequest 见 Content-Type 为 json 时会把 FormData 转成 JSON 发出，
      // 删掉后由浏览器/后端自行处理 multipart 与 boundary
      if (config.data instanceof FormData) {
        delete config.headers['Content-Type'];
      }

      // 处理请求数据中的大数精度问题
      if (
        config.data &&
        typeof config.data === 'object' &&
        !(config.data instanceof FormData)
      ) {
        config.data = serializeBigint(config.data);
      }

      // requestKey：取消同键上一条在途请求，防止慢响应返回覆盖新结果（如轮询撞用户翻页）
      const requestKey = (config as RequestConfig).requestKey;
      if (requestKey) {
        inflightByKey.get(requestKey)?.abort();
        const controller = new AbortController();
        inflightByKey.set(requestKey, controller);
        config.signal = controller.signal;
      }

      return config;
    },
    (error) => {
      // 请求错误处理
      return Promise.reject(error);
    }
  );
}

/**
 * 是否正在跳转登录页（防止多个并发 401 重复触发整页跳转）
 */
let redirectingToLogin = false;

/**
 * 登录态失效：清除本地登录信息并整页跳转到登录页
 * 适用场景：Token 过期/无效、账号被删除或禁用、非本平台签发的 Token
 */
function forceLogout() {
  clearToken();
  try {
    const userStore = useUserStore();
    userStore.logoutCallBack();
  } catch (e) {
    console.error('登出清理失败', e);
  }
  if (!redirectingToLogin) {
    redirectingToLogin = true;
    // 登录页自身发起的请求失败时无需重复跳转
    if (window.location.pathname !== '/login') {
      // 携带原路径供登录后回跳（router guard 消费 redirect 参数 / sessionStorage 镜像）
      const { pathname, search } = window.location;
      const redirect = encodeURIComponent(pathname + (search || ''));
      window.location.href = `/login?redirect=${redirect}`;
    }
  }
}

/**
 * 设置响应拦截器
 */
export function setupResponseInterceptor(instance: AxiosInstance) {
  instance.interceptors.response.use(
    (response: AxiosResponse<HttpResponse>) => {
      // 如果是 Blob 类型（文件下载），直接返回响应
      if (response.data instanceof Blob) {
        return response;
      }

      const res = response.data;

      // 根据 API 文档，code 为字符串 "200" 表示成功
      if (res.code !== BusinessCode.SUCCESS) {
        // 登录安全验证（验证码/锁定）不弹 toast，由登录组件自行处理
        const isSecurityCheck = res.code === BusinessCode.SECURITY_CHECK;
        // 根据配置决定是否显示错误提示
        const showError =
          (response.config as RequestConfig).customConfig?.showError !== false;
        if (showError && !isSecurityCheck) {
          Message.error({
            content: res.msg || tt('http.requestError'),
            duration: ERROR_MESSAGE_DURATION,
          });
        }

        // 业务 401：Token 过期/无效或账号已失效，强制登出并跳转登录页
        // （后端未提供 /auth/refresh 接口，Token 有效期内由后端滑动续期，前端无需刷新重试）
        if (res.code === BusinessCode.UNAUTHORIZED) {
          forceLogout();
          return Promise.reject(
            new ResponseError(
              res.msg || tt('http.requestError'),
              res.code,
              res.data
            )
          );
        }

        return Promise.reject(
          new ResponseError(
            res.msg || tt('http.requestError'),
            res.code,
            res.data
          )
        );
      }

      // 成功时把 AxiosResponse 拆成 Result 信封本身返回，调用方 await 到的就是 HttpResponse：
      // 这是本项目的约定（axios 的类型无法描述"拦截器换类型"），显式断言保留运行时行为
      return res as unknown as AxiosResponse<HttpResponse>;
    },
    (error) => {
      // 被主动取消的请求（requestKey 顶替 / 调用方 abort）：不是异常，静默拒绝，不提示也不计入聚合
      if (axios.isCancel(error)) {
        return Promise.reject(error);
      }

      // HTTP 状态码错误处理（非业务错误）
      let errorMsg = tt('http.requestError');

      if (error.response) {
        // 服务器返回错误响应
        const { status, data } = error.response;

        // 401 未授权：Token 过期或无效，清除登录状态并跳转登录页（不受 showError 影响）
        if (status === HttpStatus.UNAUTHORIZED) {
          forceLogout();
          return Promise.reject(error);
        }

        // 优先使用后端返回的 msg
        if (data?.msg) {
          errorMsg = data.msg;
        } else {
          // 如果后端没有返回 msg，使用默认错误消息
          switch (status) {
            case HttpStatus.BAD_REQUEST:
              errorMsg = tt('http.badRequest');
              break;
            case HttpStatus.FORBIDDEN:
              errorMsg = tt('http.forbidden');
              break;
            case HttpStatus.NOT_FOUND:
              errorMsg = tt('http.notFound');
              break;
            case HttpStatus.INTERNAL_SERVER_ERROR:
              errorMsg = tt('http.serverError');
              break;
            case HttpStatus.BAD_GATEWAY:
              errorMsg = tt('http.badGateway');
              break;
            case HttpStatus.SERVICE_UNAVAILABLE:
              errorMsg = tt('http.serviceUnavailable');
              break;
            case HttpStatus.GATEWAY_TIMEOUT:
              errorMsg = tt('http.gatewayTimeout');
              break;
            default:
              errorMsg = tt('http.failed', { status });
          }
        }
      } else if (error.request) {
        // 请求已发送但没有收到响应
        errorMsg = tt('http.networkError');
      } else {
        // 请求配置有问题
        errorMsg = error.message || tt('http.requestError');
      }

      // 静默轮询等场景（showError:false）不逐条弹错，冷却窗口内聚合为一条重试提示
      const showError =
        (error.config as RequestConfig | undefined)?.customConfig?.showError !==
        false;
      if (showError) {
        Message.error({
          content: errorMsg,
          duration: ERROR_MESSAGE_DURATION,
        });
      } else {
        notifySuppressedError();
      }
      // 带 Result 信封的非 2xx 响应（如 403 权限拦截、500 兜底 + traceId）归一化为 ResponseError：
      // 页面 catch 可统一按 e.code（JenkinsBizCode/BusinessCode）分支、e.message 即后端 msg，
      // 不再因非 2xx 而退化为 axios 通用文案（"Request failed with status code 500"）
      if (error.response?.data?.code) {
        const envelope = error.response.data as HttpResponse;
        return Promise.reject(
          new ResponseError(
            envelope.msg || errorMsg,
            envelope.code,
            envelope.data
          )
        );
      }
      return Promise.reject(error);
    }
  );
}

/**
 * 初始化所有拦截器
 */
export function setupInterceptors(instance: AxiosInstance) {
  setupRequestInterceptor(instance);
  setupResponseInterceptor(instance);
}
