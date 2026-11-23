import { http } from '@/utils/http';
import type { PageResult } from '@/api/server';
import type { Id } from './id';

/**
 * 角色信息
 */
export interface RoleItem {
  id: Id;
  code: string;
  name: string;
  /** 权限点列表；含 '*' 表示全部权限 */
  permissions: string[];
  remark: string | null;
  status: number;
  createdAt: string | null;
}

/**
 * 角色查询条件
 */
interface RoleQuery {
  code?: string;
  name?: string;
  status?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 角色保存参数（新增/编辑）
 */
export interface RoleSaveData {
  id?: Id;
  code: string;
  name: string;
  permissions: string[];
  remark?: string;
  status: number;
}

/**
 * 权限目录项（授权界面渲染用）
 */
export interface PermissionCatalogItem {
  group: string;
  code: string;
  label: string;
}

/**
 * 分页查询角色
 */
export function pageRoles(data: RoleQuery) {
  return http.post<PageResult<RoleItem>>('/role/page', data);
}

/**
 * 全部启用角色（用户分配角色下拉用）
 */
export function listEnabledRoles() {
  return http.post<RoleItem[]>('/role/list-enabled', {});
}

/**
 * 权限点目录
 */
export function fetchPermissionCatalog() {
  return http.post<PermissionCatalogItem[]>('/role/permissions', {});
}

/**
 * 新增/编辑角色
 */
export function saveRole(data: RoleSaveData) {
  return http.post<RoleItem>('/role/save', data);
}

/**
 * 删除角色
 */
export function deleteRole(id: Id) {
  return http.post<void>('/role/delete', { id });
}
