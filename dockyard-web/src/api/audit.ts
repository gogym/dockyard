import { http } from '@/utils/http';
import type { PageResult } from '@/api/server';
import type { Id } from './id';

/**
 * 操作审计日志（服务/工具链配置变更、部署操作、审批等关键动作）
 */
export interface AuditItem {
  id: Id;
  action: string;
  targetType: string; // task / service / toolchain / system / env / server ...
  targetId: Id | null;
  targetName: string | null;
  detail: string | null;
  operator: string | null;
  operatorIp: string | null;
  /** 执行结果：success=业务成功，failed=业务抛异常 */
  status: string | null;
  /** 请求方法（定时任务等非 HTTP 触发为空） */
  requestMethod: string | null;
  /** 请求 URI */
  requestUri: string | null;
  /** 业务方法耗时（毫秒） */
  durationMs: number | null;
  /** 失败原因摘要（异常类型: message，不含堆栈） */
  errorMsg: string | null;
  /** 变更前快照（仅埋点处已现成持有旧值时有值） */
  beforeSnapshot: string | null;
  /** 变更后快照 */
  afterSnapshot: string | null;
  /** 记录来源平台实例标识 */
  instanceId: string | null;
  createdAt: string;
}

/**
 * 审计日志查询
 */
interface AuditQuery {
  action?: string;
  operator?: string;
  targetType?: string;
  targetId?: Id;
  beginTime?: number;
  endTime?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 分页查询审计日志
 */
export function pageAudits(data: AuditQuery) {
  return http.post<PageResult<AuditItem>>('/audit/page', data);
}

/**
 * 导出审计日志 CSV（返回 Blob 响应，response.data 为文件流）
 */
export function exportAudits(
  data: Omit<AuditQuery, 'pageNum' | 'pageSize'> & {
    pageNum?: number;
    pageSize?: number;
  }
) {
  return http.post<Blob>('/audit/export', data, { responseType: 'blob' });
}
