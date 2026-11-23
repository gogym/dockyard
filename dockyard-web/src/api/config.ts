import { http } from '@/utils/http';

/**
 * 服务器配置节点（脱敏，不含 SSH 凭据）
 */
interface ConfigServerNode {
  name: string;
  host: string | null;
  sshPort: number | null;
  sshUser: string | null;
  authType: string | null;
  role: string | null;
  remark: string | null;
  status: number | null;
}

/**
 * 服务配置节点（机器引用用名称，敏感字段脱敏）
 */
interface ConfigServiceNode {
  name: string;
  displayName: string | null;
  deployType: string | null;
  serviceType: string | null;
  deployDir: string | null;
  defaultTag: string | null;
  tagEnvKey: string | null;
  scriptCommands: string | null;
  pipelineSteps: unknown;
  variables: Record<string, string> | null;
  deployFiles: unknown;
  defaultServerName: string | null;
  buildServerName: string | null;
  webhookBranch: string | null;
  webhookEnabled: number | null;
  cronExpression: string | null;
  cronEnabled: number | null;
  notifySuccess: number | null;
  approvalRequired: number | null;
  cleanWorkspace: number | null;
  autoRollback: number | null;
  sortOrder: number | null;
  remark: string | null;
  status: number | null;
}

/**
 * 工具链配置节点
 */
interface ConfigToolchainNode {
  name: string;
  type: string | null;
  serverName: string | null;
  homePath: string | null;
  version: string | null;
  remark: string | null;
  status: number | null;
}

/**
 * 凭据配置节点（脱敏，不含 secret）
 */
interface ConfigCredentialNode {
  name: string;
  type: string | null;
  username: string | null;
  remark: string | null;
  status: number | null;
}

/**
 * 配置数据包
 */
export interface ConfigBundle {
  version: number;
  exportedAt: string | null;
  servers: ConfigServerNode[] | null;
  services: ConfigServiceNode[] | null;
  toolchains: ConfigToolchainNode[] | null;
  credentials: ConfigCredentialNode[] | null;
}

/**
 * 单类实体处理统计
 */
interface ConfigEntityStat {
  created: number;
  updated: number;
  skipped: number;
}

/**
 * 导入结果（试运行/实际导入通用）
 */
export interface ConfigImportResult {
  dryRun: boolean;
  servers: ConfigEntityStat;
  services: ConfigEntityStat;
  toolchains: ConfigEntityStat;
  credentials: ConfigEntityStat;
  warnings: string[];
}

/**
 * 导入请求
 */
interface ConfigImportData {
  bundle: ConfigBundle;
  conflictStrategy?: 'skip' | 'overwrite';
  dryRun?: boolean;
}

/**
 * 导出配置（脱敏 JSON 数据包）
 */
export function exportConfig() {
  return http.post<ConfigBundle>('/config/export', {});
}

/**
 * 导入配置（dryRun=true 仅预览差异）
 */
export function importConfig(data: ConfigImportData) {
  return http.post<ConfigImportResult>('/config/import', data);
}
