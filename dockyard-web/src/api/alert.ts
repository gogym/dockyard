import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * 监控阈值告警规则
 */
export interface AlertRule {
  id: Id;
  /** 服务器 ID（0=全部服务器） */
  serverId: Id;
  /** 服务器名称（全部服务器时为空） */
  serverName?: string | null;
  /** 指标：cpu/mem/disk */
  metric: 'cpu' | 'mem' | 'disk' | string;
  /** 比较符：gt 大于 / lt 小于 */
  comparator: 'gt' | 'lt' | string;
  /** 阈值（百分比） */
  threshold: number;
  /** 冷却时间（分钟） */
  cooldownMinutes: number;
  /** 1 启用 0 停用 */
  enabled: number;
}

/**
 * 监控告警记录
 */
export interface AlertLog {
  id: Id;
  ruleId: Id;
  serverId: Id;
  serverName?: string | null;
  metric: string;
  comparator: string;
  threshold: number;
  actualValue?: number | null;
  message?: string | null;
  /** 1 已推送通知 0 未推送 */
  notified: number;
  checkedAt?: string | null;
  createdAt?: string | null;
}

interface AlertRuleSaveData {
  id?: Id;
  serverId?: Id;
  metric: string;
  comparator: string;
  threshold: number;
  cooldownMinutes?: number;
  enabled?: number;
}

/**
 * 告警规则列表
 */
export function listAlertRules() {
  return http.post<AlertRule[]>('/alert/rule/list', {});
}

/**
 * 保存告警规则（新增/编辑）
 */
export function saveAlertRule(data: AlertRuleSaveData) {
  return http.post<AlertRule>('/alert/rule/save', data);
}

/**
 * 删除告警规则
 */
export function deleteAlertRule(id: Id) {
  return http.post<null>('/alert/rule/delete', { id });
}

/**
 * 告警记录列表（按时间倒序）
 */
export function listAlertLogs(data: { serverId?: Id; limit?: number }) {
  return http.post<AlertLog[]>('/alert/log/list', data);
}
