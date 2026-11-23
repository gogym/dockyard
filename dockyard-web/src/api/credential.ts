import { http } from '@/utils/http';
import type { PageResult } from './server';
import type { Id } from './id';

/**
 * 凭据类型（与后端 CredentialSaveReq.TYPES 对齐）
 */
export const CREDENTIAL_TYPES = [
  'git_token',
  'registry',
  'username_password',
  'secret',
] as const;

type CredentialType = (typeof CREDENTIAL_TYPES)[number];

/**
 * 凭据信息（不含明文）
 */
export interface CredentialItem {
  id: Id;
  name: string;
  type: CredentialType | string;
  username: string | null;
  secretMasked: string; // 脱敏展示
  remark: string;
  status: number; // 1 启用 0 停用
  createdAt: string;
  updatedAt: string;
}

/**
 * 凭据列表查询
 */
interface CredentialQuery {
  name?: string;
  type?: string;
  status?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 凭据保存请求（编辑时 secret 传空表示不修改）
 */
export interface CredentialSaveData {
  id?: Id;
  name: string;
  type: CredentialType | string;
  username?: string;
  secret?: string;
  remark?: string;
  status: number;
}

/**
 * 分页查询凭据
 */
export function pageCredentials(data: CredentialQuery) {
  return http.post<PageResult<CredentialItem>>('/credential/page', data);
}

/**
 * 启用中的凭据列表（步骤编排器下拉）
 */
export function listEnabledCredentials() {
  return http.post<CredentialItem[]>('/credential/list-enabled', {});
}

/**
 * 保存（新增/编辑）凭据
 */
export function saveCredential(data: CredentialSaveData) {
  return http.post<CredentialItem>('/credential/save', data);
}

/**
 * 删除凭据（被流水线引用时后端拒绝）
 */
export function deleteCredential(id: Id) {
  return http.post<void>('/credential/delete', { id });
}
