import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * API Token 列表项
 */
export interface ApiTokenItem {
  id: Id;
  name: string;
  /** 明文前缀（识别用） */
  tokenPrefix: string;
  /** 授权范围（逗号分隔权限点，空=仅登录身份） */
  scope: string | null;
  /** 状态：1-启用 0-已吊销 */
  status: number;
  expiresAt: string | null;
  lastUsedAt: string | null;
  lastUsedIp: string | null;
  createdAt: string | null;
}

/**
 * 创建 API Token 响应（token 明文仅此一次返回）
 */
interface ApiTokenCreated extends ApiTokenItem {
  token: string;
}

/**
 * 我的 Token 列表
 * GET /auth/token/list
 */
export function listApiTokens() {
  return http.get<ApiTokenItem[]>('/auth/token/list');
}

/**
 * 创建 Token（明文仅返回一次）
 * POST /auth/token/create
 */
export function createApiToken(data: {
  name: string;
  scope?: string;
  expiresDays?: number;
}) {
  return http.post<ApiTokenCreated>('/auth/token/create', data);
}

/**
 * 吊销 Token（仅限本人）
 * POST /auth/token/revoke
 */
export function revokeApiToken(id: Id) {
  return http.post<void>('/auth/token/revoke', { id });
}
