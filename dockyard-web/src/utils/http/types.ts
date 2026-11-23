import type { AxiosRequestConfig } from 'axios';

/**
 * HTTP 响应数据结构
 * 根据 API 文档，所有接口返回统一的 Result<T> 结构
 */
export interface HttpResponse<T = unknown> {
  code: string; // 状态码（字符串类型），成功为 "200"
  msg: string; // 响应消息
  data: T; // 具体数据内容
}

/**
 * 标准 HTTP 状态码（用于网络错误处理）
 */
export enum HttpStatus {
  OK = 200,
  BAD_REQUEST = 400, // 请求参数错误
  UNAUTHORIZED = 401, // 未授权
  FORBIDDEN = 403, // 禁止访问
  NOT_FOUND = 404, // 资源不存在
  INTERNAL_SERVER_ERROR = 500, // 服务器内部错误
  BAD_GATEWAY = 502, // 网关错误
  SERVICE_UNAVAILABLE = 503, // 服务不可用
  GATEWAY_TIMEOUT = 504, // 网关超时
}

/**
 * 业务状态码（后端返回的 code 字段）
 */
export enum BusinessCode {
  SUCCESS = '200', // 成功
  UNAUTHORIZED = '401', // 未授权/Token 失效
  FORBIDDEN = '403', // 拒绝访问
  SECURITY_CHECK = '4008', // 登录安全验证（验证码/账号锁定），由登录组件自行处理
}

/**
 * Jenkins 部署平台业务错误码（与后端 JenkinsErrorCode 枚举一一对应，5xxxx 段）
 * 业务失败判定一律按 code 分支，禁止再按 msg 中文原文匹配
 */
export enum JenkinsBizCode {
  VALIDATION_FAILED = '51000', // 参数校验失败（data.errors 携带字段级错误）
  DEPLOY_CONFLICT = '51101', // 并发部署冲突：已有部署任务/发布在执行中
  OPERATION_NOT_ALLOWED = '51102', // 当前状态不允许该操作（如任务不在待审批状态）
  COMMAND_EXEC_FAILED = '51103', // 目标机命令执行失败
  REMOTE_UNREACHABLE = '51104', // 凭据无效或目标服务器不可达
  RESOURCE_NOT_FOUND = '51201', // 资源不存在
  PERMISSION_DENIED = '51301', // 权限不足（业务层抛出；HTTP 拦截器路径仍为 403）
  NOT_LOGIN = '51302', // 未登录（业务层抛出；HTTP 拦截器路径仍为 401）
  SYSTEM_ERROR = '51999', // 兜底系统错误（data.traceId 可关联服务端日志）
}

/**
 * 自定义请求配置
 */
export interface RequestConfig extends AxiosRequestConfig {
  /**
   * 在途请求去重键：同 key 的新请求发起时自动取消上一条在途请求
   * （内部经 AbortController 走 axios 原生 signal）
   * 典型场景：5s 轮询与用户手动翻页竞争同一接口
   */
  requestKey?: string;
  /**
   * 自定义配置项
   */
  customConfig?: {
    /**
     * 是否显示错误提示，默认 true；
     * 轮询等"静默重试"场景传 false，错误聚合为一条"网络异常，正在重试"
     */
    showError?: boolean;
    /**
     * 是否显示 loading，默认 false
     */
    showLoading?: boolean;
  };
}

/**
 * 请求方法枚举
 */
export enum RequestMethod {
  GET = 'GET',
  POST = 'POST',
  PUT = 'PUT',
  DELETE = 'DELETE',
  PATCH = 'PATCH',
}

/**
 * 业务响应错误（携带服务端返回的 data，用于登录安全状态等场景）
 */
export class ResponseError<T = any> extends Error {
  public readonly data?: T;

  public readonly code?: string;

  constructor(msg: string, code?: string, data?: T) {
    super(msg);
    this.name = 'ResponseError';
    this.code = code;
    this.data = data;
  }
}
