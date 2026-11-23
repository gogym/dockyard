import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * DORA 报表单日统计桶
 */
interface DoraDailyBucket {
  date: string; // yyyy-MM-dd
  total: number;
  success: number;
  failed: number;
}

/**
 * DORA 报表单服务统计桶
 */
interface DoraServiceBucket {
  serviceId: Id;
  serviceName: string;
  total: number;
  success: number;
  failed: number;
  successRate: number;
  avgCostMs: number;
}

/**
 * 部署效能（DORA）报表
 */
export interface DoraReport {
  days: number;
  totalDeploy: number;
  successCount: number;
  failedCount: number;
  canceledCount: number;
  successRate: number;
  rollbackCount: number;
  avgCostMs: number;
  /** 平均恢复时长（分钟），无失败样本为 null */
  mttrMinutes: number | null;
  daily: DoraDailyBucket[];
  byService: DoraServiceBucket[];
}

/**
 * 部署效能报表（按服务/环境/时间窗聚合）
 * POST /report/dora
 */
export function fetchDoraReport(
  data: { days?: number; serviceId?: Id; envId?: Id } = {}
) {
  return http.post<DoraReport>('/report/dora', data);
}
