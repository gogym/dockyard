import { http } from '@/utils/http';
import type { RequestConfig } from '@/utils/http';
import type { Id } from './id';

/**
 * 分支/标签引用信息（ls-remote 直查远端）
 */
export interface RepoRef {
  name: string;
  commit: string;
}

/**
 * 分支与标签列表结果
 */
interface RepoRefsResult {
  branches: RepoRef[];
  tags: RepoRef[];
  defaultBranch: string;
}

/**
 * 提交摘要（历史列表项）
 */
export interface RepoCommit {
  sha: string;
  shortSha: string;
  author: string;
  email: string;
  date: string;
  subject: string;
  message: string;
}

/**
 * 提交历史结果
 */
interface RepoCommitsResult {
  ref: string;
  head: string;
  commits: RepoCommit[];
}

/**
 * 提交详情（信息 + 变更内容）
 */
export interface RepoCommitDetail extends RepoCommit {
  parents: number;
  diff: string;
}

/**
 * 分支与标签列表（ls-remote 直查远端，不落盘）
 * @param config 透传请求配置：部署弹窗的分支下拉为尽力而为场景，可传 showError:false 静默「未配置拉取源码步骤」等提示
 */
export function fetchRepoRefs(serviceId: Id, config?: RequestConfig) {
  return http.post<RepoRefsResult>('/repo/refs', { serviceId }, config);
}

/**
 * 提交历史（最近 limit 条，按 ref 解析；ref 为空用默认分支）
 */
export function fetchRepoCommits(serviceId: Id, ref?: string, limit = 100) {
  return http.post<RepoCommitsResult>('/repo/commits', {
    serviceId,
    ref,
    limit,
  });
}

/**
 * 提交详情（提交信息 + 与父提交的变更内容）
 */
export function fetchRepoCommit(serviceId: Id, sha: string) {
  return http.post<RepoCommitDetail>('/repo/commit', { serviceId, sha });
}

/**
 * 两个提交/分支/标签之间的变更内容
 */
export function fetchRepoDiff(serviceId: Id, from: string, to: string) {
  return http.post<{ from: string; to: string; diff: string }>('/repo/diff', {
    serviceId,
    from,
    to,
  });
}
