import { http } from '@/utils/http';
import type { PageResult } from './server';
import type { Id } from './id';

/**
 * 步骤类型白名单（与后端 PipelineStepDef.TYPES 对齐）
 */
export const STEP_TYPES = [
  'git_checkout',
  'script',
  'docker_login',
  'docker_build',
  'docker_push',
  'docker_run',
  'deploy_files',
  'remote_script',
  'image_transfer',
  'compose_deploy',
  'health_check',
] as const;

export type StepType = (typeof STEP_TYPES)[number];

/**
 * 流水线步骤定义（服务配置中的一步，与后端 PipelineStepDef 对齐）
 */
export interface PipelineStep {
  type: StepType;
  name: string;
  // 编辑态与后端结构动态变化（commandsText/toolchainIds/buildArgs 行等），使用宽松索引类型
  config: Record<string, any>;
  /** 执行条件表达式（空=始终执行；支持 ${VAR} 占位符与 ==/!=/contains） */
  condition?: string;
  /** 失败容忍：步骤失败记录后继续执行后续步骤，不终止流水线 */
  continueOnError?: boolean;
  /** 人工确认卡点：执行到该步骤时任务暂停，审批通过后从该步继续 */
  manualConfirm?: boolean;
  /** 步骤单次尝试最长执行时间（秒，10~7200，空/0=不限）：超时中断命令，本次按失败计 */
  timeoutSeconds?: number;
  /** 失败重试次数（额外尝试次数，0~10，默认 0）：超时也算失败，手动取消不重试 */
  retryCount?: number;
  /** 重试间隔秒（1~600，默认 10，仅 retryCount > 0 时生效） */
  retryIntervalSeconds?: number;
  /** 并行组号（连续相同非零组号的步骤并行执行，空/0=串行） */
  parallelGroup?: number;
}

/**
 * 服务部署文件（随服务配置存库，deploy_files 步骤下发到目标服务器部署目录）
 */
export interface DeployFileDef {
  path: string; // 相对部署目录的路径，如 docker-compose.yml
  content: string; // 文件全文
  mode?: string; // 644-普通文件（默认）755-可执行脚本
}

/**
 * 纳管服务信息
 */
export interface ServiceItem {
  id: Id;
  name: string; // compose 服务名
  displayName: string;
  deployType: string; // docker_compose / custom_script
  serviceType: string; // backend / frontend / infra
  deployDir: string; // docker compose 项目目录（docker_compose 类型必填）
  healthCheckUrl: string;
  healthTimeoutSeconds: number;
  healthIntervalSeconds: number;
  defaultTag: string;
  tagEnvKey: string; // compose .env 中的镜像 tag 变量名
  scriptCommands: string; // custom_script 命令序列 JSON
  pipelineSteps: PipelineStep[] | null; // 流水线步骤定义（为空时后端按 deployType 合成默认步骤）
  variables: Record<string, string> | null; // 服务级变量组（步骤配置中 ${KEY} 引用）
  deployFiles: DeployFileDef[] | null; // 旧服务级部署文件（已改为步骤 config.files，仅用于迁移旧数据）
  defaultServerId: Id | null; // 默认部署服务器（webhook/定时触发用）
  buildServerId: Id | null; // 构建机服务器（为空时构建类步骤在平台本机执行）
  webhookToken: string | null; // Webhook 触发令牌
  webhookBranch: string | null; // 分支匹配规则（空=全部；xxx* 前缀通配）
  webhookEnabled: number; // 1 启用 0 停用
  cronExpression: string | null; // 定时构建 cron（Spring 6 位）
  cronEnabled: number; // 1 启用 0 停用
  notifyChannelIds: Id[] | null; // 选用的全局通知渠道（部署成败通知投递目标）
  notifySuccess: number; // 部署成功也发送通知：1 开启 0 关闭
  approvalRequired: number; // 部署需审批：1 开启 0 关闭
  cleanWorkspace: number; // 部署成功后自动清理本机工作区：1 开启 0 关闭
  autoRollback: number; // 部署失败自动回滚：1 开启 0 关闭
  sortOrder: number;
  remark: string;
  status: number; // 1 启用 0 停用
  createdAt: string;
  updatedAt: string;
}

/**
 * 服务列表查询
 */
interface ServiceQuery {
  name?: string;
  serviceType?: string;
  status?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 服务保存请求
 */
export interface ServiceSaveData {
  id?: Id;
  name: string;
  displayName: string;
  deployType: string;
  serviceType: string;
  deployDir?: string;
  defaultTag?: string;
  tagEnvKey?: string;
  scriptCommands?: string;
  pipelineSteps?: PipelineStep[]; // 步骤编排（敏感字段 token/password 前端传明文，后端加密存储）
  variables?: Record<string, string>; // 服务级变量组
  deployFiles?: DeployFileDef[]; // 旧字段：文件已随步骤 config.files 提交，不再写入
  defaultServerId?: Id;
  buildServerId?: Id | null; // 构建机（为空时构建类步骤在平台本机执行）
  webhookBranch?: string;
  webhookEnabled?: number;
  cronExpression?: string;
  cronEnabled?: number;
  notifyChannelIds?: Id[]; // 选用的全局通知渠道（空数组=清空选用）
  notifySuccess?: number;
  approvalRequired?: number;
  cleanWorkspace?: number;
  autoRollback?: number;
  sortOrder?: number;
  remark?: string;
  status: number;
}

/**
 * 分页查询服务
 */
export function pageServices(data: ServiceQuery) {
  return http.post<PageResult<ServiceItem>>('/service/page', data);
}

/**
 * 查询启用中的服务（发起部署时下拉）
 */
export function listEnabledServices() {
  return http.post<ServiceItem[]>('/service/list-enabled');
}

/**
 * 保存（新增/编辑）服务
 */
export function saveService(data: ServiceSaveData) {
  return http.post<ServiceItem>('/service/save', data);
}

/**
 * 删除服务
 */
export function deleteService(id: Id) {
  return http.post<void>('/service/delete', { id });
}

/**
 * 批量启用/停用
 */
export function batchServiceStatus(ids: Id[], status: number) {
  return http.post<void>('/service/batch-status', { ids, status });
}

/**
 * 重新生成 Webhook 触发令牌（旧 URL 立即失效）
 */
export function regenerateWebhookToken(id: Id) {
  return http.post<ServiceItem>('/service/webhook-token', { id });
}

/**
 * 复制服务编排（副本默认禁用，名称自动去重）
 */
export function copyService(id: Id) {
  return http.post<ServiceItem>('/service/copy', { id });
}

/**
 * 定时构建立即执行一次（按服务 cron 配置的部署参数）
 */
export function runCronNow(id: Id) {
  return http.post<void>('/service/cron-run', { id });
}
