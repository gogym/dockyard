import { http } from '@/utils/http';
import type { PageResult } from '@/api/server';
import type { Id } from './id';

/**
 * 当前登录用户信息响应
 */
export interface UserInfo {
  account: string;
  nickname: string;
  roles: string[];
  permissions: string[];
}

/**
 * 获取当前登录用户信息
 * POST /auth/info
 */
export function getUserInfo() {
  return http.post<UserInfo>('/auth/info');
}

/**
 * 用户管理列表项
 */
export interface UserItem {
  id: Id;
  account: string;
  nickname: string;
  roleIds: Id[];
  roleNames: string[];
  remark: string | null;
  status: number;
  lastLoginAt: string | null;
  createdAt: string | null;
}

/**
 * 用户查询条件
 */
interface UserQuery {
  account?: string;
  nickname?: string;
  status?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 用户保存参数（新增/编辑）
 */
export interface UserSaveData {
  id?: Id;
  account: string;
  /** sha256(明文) 摘要；编辑时留空表示不修改密码 */
  password?: string;
  nickname: string;
  roleIds: Id[];
  remark?: string;
  status: number;
}

/**
 * 分页查询用户
 */
export function pageUsers(data: UserQuery) {
  return http.post<PageResult<UserItem>>('/user/page', data);
}

/**
 * 新增/编辑用户
 */
export function saveUser(data: UserSaveData) {
  return http.post<UserItem>('/user/save', data);
}

/**
 * 重置用户密码（password 为 sha256 摘要）
 */
export function resetUserPassword(id: Id, password: string) {
  return http.post<void>('/user/reset-password', { id, password });
}

/**
 * 删除用户
 */
export function deleteUser(id: Id) {
  return http.post<void>('/user/delete', { id });
}

/**
 * 当前登录用户个人资料
 */
export interface UserProfile {
  id: Id;
  account: string;
  nickname: string;
  /** 角色编码列表 */
  roles: string[];
  /** 角色名称列表（展示用） */
  roleNames: string[];
  /** 权限点列表；含 '*' 表示全部权限 */
  permissions: string[];
  /** 是否超级管理员（配置文件兜底账号或含 '*' 权限） */
  superAdmin: boolean;
  remark: string | null;
  /** 状态：1-启用 0-禁用 */
  status: number | null;
  lastLoginAt: string | null;
  createdAt: string | null;
}

/**
 * 获取当前登录用户个人资料
 */
export function getUserProfile() {
  return http.post<UserProfile>('/auth/profile');
}

/**
 * 修改当前用户昵称
 */
export function updateUserNickname(nickname: string) {
  return http.post<void>('/auth/profile/nickname', { nickname });
}

/**
 * 修改当前用户密码（old/new 均为 sha256 摘要）
 */
export function changeUserPassword(data: {
  oldPassword: string;
  newPassword: string;
}) {
  return http.post<void>('/auth/profile/password', data);
}
