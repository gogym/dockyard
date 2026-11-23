import axios from 'axios';
import { setupInterceptors } from './interceptors';

/**
 * 创建 axios 实例
 * 大数精度由后端保证：dockyard-server 的 JacksonConfig 对超出 JS 安全整数（±(2^53-1)）
 * 的 Long 序列化为带引号字符串，故 ID 运行时为 string——前端不得对其做算术，比较用 String() 归一
 */
export const http = axios.create({
  // development 模式使用相对路径，通过 Vite 代理转发
  // 其他模式（production/preview）使用环境变量配置的完整地址
  baseURL: import.meta.env.VITE_API_BASE_URL,
  timeout: 30000,
  headers: {
    'Content-Type': 'application/json',
  },
});

// 初始化拦截器
setupInterceptors(http);

export default http;
