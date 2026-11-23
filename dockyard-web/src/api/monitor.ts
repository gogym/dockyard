import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * 服务器资源指标（实时 / 历史通用）
 */
export interface MonitorMetric {
  serverId: Id;
  serverName?: string;
  success: boolean;
  message?: string | null;
  os?: string | null;
  cpuPercent?: number | null;
  memTotal?: number | null;
  memUsed?: number | null;
  memPercent?: number | null;
  diskTotal?: number | null;
  diskUsed?: number | null;
  diskPercent?: number | null;
  loadAvg?: number | null;
  cpuCores?: number | null;
  cpuModel?: string | null;
  cpuMhz?: number | null;
  collectedAt?: string | null;
}

/**
 * 历史查询参数
 */
interface MonitorHistoryQuery {
  serverId: Id;
  beginTime?: number;
  endTime?: number;
  limit?: number;
}

/**
 * 实时采集资源指标
 */
export function fetchRealtimeMetric(serverId: Id) {
  return http.post<MonitorMetric>('/monitor/realtime', { id: serverId });
}

/**
 * 查询历史资源指标
 */
export function fetchMetricHistory(data: MonitorHistoryQuery) {
  return http.post<MonitorMetric[]>('/monitor/history', data);
}
