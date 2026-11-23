import { http } from '@/utils/http';
import type { PageResult } from '@/api/server';
import type { Id } from './id';

/**
 * 触发日志项
 */
export interface TriggerLogItem {
  id: Id;
  source: string; // webhook / cron / manual
  serviceId: Id | null;
  serviceName: string | null;
  branch: string | null;
  result: string; // success / skipped / failed
  message: string | null;
  taskId: Id | null;
  triggerBy: string | null;
  createdAt: string | null;
}

/**
 * 触发日志查询条件
 */
interface TriggerLogQuery {
  source?: string;
  serviceName?: string;
  result?: string;
  beginTime?: number;
  endTime?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 触发器配置与下次执行时间
 */
export interface TriggerSchedule {
  serviceId: Id;
  serviceName: string;
  displayName: string | null;
  status: number;
  webhookEnabled: number | null;
  webhookBranch: string | null;
  cronEnabled: number | null;
  cronExpression: string | null;
  nextFireTime: string | null;
  lastResult: string | null;
  lastTriggerAt: string | null;
}

/**
 * 触发日志分页
 */
export function pageTriggerLogs(data: TriggerLogQuery) {
  return http.post<PageResult<TriggerLogItem>>('/trigger/page', data);
}

/**
 * 触发器配置与下次执行时间
 */
export function fetchTriggerSchedules() {
  return http.post<TriggerSchedule[]>('/trigger/schedules', {});
}

/**
 * 手动触发部署
 */
export function fireTrigger(serviceId: Id, deployTag?: string) {
  return http.post<TriggerLogItem>('/trigger/fire', { serviceId, deployTag });
}
