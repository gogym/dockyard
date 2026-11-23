import httpInstance from './core';

// 导出 axios 实例
export { httpInstance as http };
export default httpInstance;

// 导出类型定义
export type { HttpResponse, RequestConfig, RequestMethod } from './types';
export { HttpStatus, BusinessCode } from './types';

/**
 * 便捷请求方法
 * 使用 bind 确保调用时 this 指向正确
 */
export const request = httpInstance.request.bind(httpInstance);
export const get = httpInstance.get.bind(httpInstance);
export const post = httpInstance.post.bind(httpInstance);
const put = httpInstance.put.bind(httpInstance);
export const patch = httpInstance.patch.bind(httpInstance);
export const head = httpInstance.head.bind(httpInstance);
export const options = httpInstance.options.bind(httpInstance);
