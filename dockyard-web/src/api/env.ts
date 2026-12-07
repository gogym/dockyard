import { http } from '@/utils/http';
import type { RequestConfig } from '@/utils/http';
import type { Id } from './id';

/**
 * 部署环境（dev/staging/prod 等，含晋级链/发布窗口/冻结期）
 */
export interface EnvInfo {
  id: Id;
  code: string;
  name: string;
  sortOrder: number;
  /** 晋级来源环境ID（null=可直接发布） */
  promoteFrom: Id | null;
  promoteFromName?: string | null;
  requireApproval: number;
  windowEnabled: number;
  windowStart: string | null;
  windowEnd: string | null;
  /** 窗口生效日（1-周一…7-周日，逗号分隔，空=每天） */
  windowDays: string | null;
  /** 冻结期：1-冻结 0-正常 */
  frozen: number;
  frozenReason: string | null;
  freezeUntil: string | null;
  status: number;
  createdAt: string | null;
  updatedAt: string | null;
}

/**
 * 环境保存请求（窗口时间 HH:mm，冻结随保存提交）
 */
interface EnvSaveData {
  id?: Id;
  code: string;
  name: string;
  sortOrder?: number;
  promoteFrom?: Id | null;
  requireApproval?: number;
  windowEnabled?: number;
  windowStart?: string;
  windowEnd?: string;
  windowDays?: string;
  frozen?: number;
  frozenReason?: string;
  /** 自动解冻时间（epoch 毫秒） */
  freezeUntil?: number;
}

/**
 * 服务×环境配置项
 */
export interface ServiceEnvItem {
  envId: Id;
  envCode: string | null;
  envName: string | null;
  serverId: Id;
  tag: string | null;
  profile: string | null;
}

/**
 * 环境列表
 * POST /env/list
 */
export function listEnvs() {
  return http.post<EnvInfo[]>('/env/list');
}

/**
 * 保存环境（新增/编辑）
 * POST /env/save
 */
export function saveEnv(data: EnvSaveData) {
  return http.post<EnvInfo>('/env/save', data);
}

/**
 * 删除环境（被引用时后端拒绝）
 * POST /env/delete
 */
export function deleteEnv(id: Id) {
  return http.post<void>('/env/delete', { id });
}

/**
 * 服务的环境配置列表
 * POST /env/service-config/list
 * @param config 透传请求配置：发起部署弹窗为 Profile 下拉做候选补全，属于尽力而为场景，可传 showError:false 静默提示
 */
export function listServiceEnvConfig(serviceId: Id, config?: RequestConfig) {
  return http.post<ServiceEnvItem[]>(
    '/env/service-config/list',
    { serviceId },
    config
  );
}

/**
 * 保存服务的环境配置（全量覆盖）
 * POST /env/service-config/save
 */
export function saveServiceEnvConfig(data: {
  serviceId: Id;
  items: {
    envId: Id;
    serverId: Id;
    tag?: string | null;
    profile?: string | null;
  }[];
}) {
  return http.post<void>('/env/service-config/save', data);
}

/**
 * 跨环境晋级（以来源环境最近成功版本向目标环境发起部署）
 * POST /deploy/promote
 */
export function promoteDeploy(data: {
  serviceId: Id;
  fromEnvId: Id;
  toEnvId: Id;
  deployTag?: string;
}) {
  return http.post<unknown>('/deploy/promote', data);
}
