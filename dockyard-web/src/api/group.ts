import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * 编排组内的单个服务项（保存请求用）
 */
interface GroupItemData {
  serviceId: Id;
  /** 部署服务器（为空时后端回退服务默认部署服务器） */
  serverId?: Id | null;
  /** 镜像 tag（为空时后端取服务默认 tag） */
  tag?: string | null;
}

/**
 * 保存编排组请求（组内服务按 items 顺序串行发布）
 */
interface GroupSaveData {
  id?: Id;
  name: string;
  remark?: string;
  status?: number;
  /** 失败策略：abort 中止剩余（默认）/ continue 跳过失败继续 */
  failPolicy?: 'abort' | 'continue';
  items: GroupItemData[];
}

/**
 * 编排组列表项（GroupResp）
 */
export interface GroupInfo {
  id: Id;
  name: string;
  remark: string | null;
  status: number;
  /** 失败策略：abort 中止剩余（默认）/ continue 跳过失败继续 */
  failPolicy: 'abort' | 'continue' | string;
  items: {
    serviceId: Id;
    serverId: Id;
    tag: string | null;
  }[];
  createdAt: string | null;
  updatedAt: string | null;
}

/**
 * 发布记录内的服务项进度（GroupRunResp.GroupRunItem）
 */
interface GroupRunItem {
  serviceName: string;
  serverName: string;
  tag: string | null;
  taskId: Id | null;
  /** 部署任务状态：pending/running/awaiting_approval/success/failed/canceled */
  taskStatus: string | null;
  taskError: string | null;
}

/**
 * 发布记录（GroupRunResp）
 */
export interface GroupRun {
  id: Id;
  groupId: Id;
  groupName: string;
  status: string;
  currentIndex: number;
  items: GroupRunItem[];
  triggerBy: string;
  startTime: string | null;
  endTime: string | null;
  errorMsg: string | null;
}

/**
 * 编排组列表（全量）
 * POST /group/list
 */
export function listGroups() {
  return http.post<GroupInfo[]>('/group/list');
}

/**
 * 保存编排组（新增/编辑）
 * POST /group/save
 */
export function saveGroup(data: GroupSaveData) {
  return http.post<GroupInfo>('/group/save', data);
}

/**
 * 删除编排组（发布中的组不可删除）
 * POST /group/delete
 */
export function deleteGroup(id: Id) {
  return http.post<void>('/group/delete', { id });
}

/**
 * 一键发布（组内服务串行部署，前一个成功后自动触发下一个）
 * POST /group/publish
 */
export function publishGroup(id: Id) {
  return http.post<GroupRun>('/group/publish', { id });
}

/**
 * 发布记录列表（最近 50 条；groupId/status 可选过滤，进度轮询数据源）
 * POST /group/runs
 */
export function listGroupRuns(params?: { groupId?: Id; status?: string }) {
  return http.post<GroupRun[]>('/group/runs', params || {});
}

/**
 * 失败服务单独重跑（对发布记录中指定序号的服务重新创建部署任务）
 * POST /group/rerun-item
 */
export function rerunGroupItem(runId: Id, index: number) {
  return http.post<number>('/group/rerun-item', { runId, index });
}
