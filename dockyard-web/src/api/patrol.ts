import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * 服务健康巡检结果
 */
export interface PatrolItem {
  id: Id;
  serviceId: Id;
  serviceName?: string | null;
  serverId?: Id | null;
  serverName?: string | null;
  /** healthy / unhealthy / skipped */
  status: string;
  message?: string | null;
  costMs?: number | null;
  checkedAt?: string | null;
}

/**
 * 巡检结果列表（按时间倒序）
 */
export function listPatrolLogs(data: { serviceId?: Id; limit?: number } = {}) {
  return http.post<PatrolItem[]>('/patrol/list', data);
}

/**
 * 手动触发一次全量巡检
 */
export function runPatrol() {
  return http.post<number>('/patrol/run', {});
}
