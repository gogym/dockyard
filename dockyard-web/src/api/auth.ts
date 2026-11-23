import { http } from '@/utils/http';

/**
 * 登录请求参数
 */
export interface LoginData {
  account: string;
  password: string;
  clientType: string; // 客户端类型：admin（管理端）/ app（移动端）
  captchaId?: string; // 滑块验证码ID（触发验证码要求后必传）
  captchaX?: number; // 滑块验证码 X 坐标（触发验证码要求后必传）
}

/**
 * 登录安全状态信息
 */
interface LoginSecurityInfo {
  failCount: number; // 连续失败次数
  needCaptcha: boolean; // 是否需要滑块验证码
  locked: boolean; // 账号是否被锁定
  remainSeconds: number; // 锁定剩余秒数
  message: string; // 提示信息
}

/**
 * 登录响应数据
 */
interface LoginResp {
  token?: string;
  expiresAt?: number; // Token 过期时间戳（毫秒）
  clientType?: string; // 客户端类型
  security?: LoginSecurityInfo; // 登录安全状态（登录失败时携带，jenkins 后端暂无）
}

/**
 * 用户登录获取 Token
 * @param data - 登录凭证
 */
export function login(data: LoginData) {
  return http.post<LoginResp>('/auth/login', data);
}

/**
 * 用户登出，使 Token 失效
 */
export function logout() {
  return http.post('/auth/logout');
}
