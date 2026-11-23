import { http } from '@/utils/http';
import type { PageResult } from '@/api/server';
import type { Id } from './id';

/**
 * 构建工具链（部署系统所在平台本机或指定构建机上的 JDK/Maven/Node/Gradle 等环境）
 */
export interface ToolchainItem {
  id: Id;
  name: string;
  type: string; // jdk / maven / node / gradle
  serverId: Id | null; // 归属构建机，恒为真实服务器 id（平台本机即 is_local=1 记录的真实 id，不再以 null 表示）
  serverName: string | null;
  homePath: string;
  version: string | null;
  lastProbedAt: string | null; // 最近探测时间，用于判断版本快照是否过期
  lastProbeOk: boolean | null; // 最近一次探测是否成功（null-未探测过；持久化失败状态）
  lastProbeError: string | null; // 最近一次探测失败原因
  remark: string;
  status: number; // 1 启用 0 停用
  createdAt: string;
  updatedAt: string;
}

/**
 * 工具链列表查询
 */
interface ToolchainQuery {
  name?: string;
  type?: string;
  status?: number;
  /** 所属机器 ID：真实服务器 id（含平台本机记录），不传查全部 */
  serverId?: Id;
  pageNum: number;
  pageSize: number;
}

/**
 * 工具链保存请求（后端在所属机器上自动探测版本，serverId 必为真实 id）
 */
export interface ToolchainSaveData {
  id?: Id;
  name: string;
  type: string;
  serverId?: Id | null;
  homePath: string;
  remark?: string;
  status: number;
}

/**
 * 自动探测请求（serverId 为真实机器 id：平台本机本机扫，构建机经 SSH）
 */
interface ToolchainDetectQuery {
  type?: string;
  serverId?: Id | null;
}

/**
 * 自动探测结果
 */
export interface ToolchainDetectCandidate {
  type: string;
  homePath: string;
  version: string | null;
  source: string; // env / path / scan
  sourceDetail: string | null;
  registered: boolean;
  toolchainId: Id | null;
}

/**
 * 批量纳管条目
 */
export interface ToolchainBatchItem {
  type: string;
  homePath: string;
  version?: string | null;
}

/**
 * 分页查询工具链
 */
export function pageToolchains(data: ToolchainQuery) {
  return http.post<PageResult<ToolchainItem>>('/toolchain/page', data);
}

/**
 * 保存（新增/编辑）工具链
 */
export function saveToolchain(data: ToolchainSaveData) {
  return http.post<ToolchainItem>('/toolchain/save', data);
}

/**
 * 删除工具链
 */
export function deleteToolchain(id: Id, force = false) {
  // force=true：被服务引用时仍删除，后端自动清理服务步骤中的 toolchainIds 引用
  return http.post<void>('/toolchain/delete', { id, force });
}

/**
 * 重新探测工具链版本
 */
export function reProbeToolchain(id: Id) {
  return http.post<ToolchainItem>('/toolchain/re-probe', { id });
}

/**
 * 保存前路径验证结果（后端不抛异常，失败原因经 error 返回）
 */
export interface ToolchainVerifyResult {
  ok: boolean;
  version: string | null;
  error: string | null;
}

/**
 * 验证安装主目录：在所属机器上试探测指定路径（保存前预检，避免保存后才暴露不可用）
 */
export function verifyToolchain(data: {
  type: string;
  homePath: string;
  serverId?: Id | null;
}) {
  return http.post<ToolchainVerifyResult>('/toolchain/verify', data);
}

/**
 * 自动探测工具链安装目录（平台本机或指定构建机）
 */
export function detectToolchains(data: ToolchainDetectQuery) {
  return http.post<ToolchainDetectCandidate[]>('/toolchain/detect', data);
}

/**
 * 批量纳管探测到的工具链（名称按类型+版本自动生成）
 */
export function batchAddToolchains(data: {
  serverId?: Id | null;
  items: ToolchainBatchItem[];
}) {
  return http.post<ToolchainItem[]>('/toolchain/batch-add', data);
}

/**
 * 全部启用中的工具链（源码构建步骤下拉选择用）
 */
export function listEnabledToolchains() {
  return http.post<ToolchainItem[]>('/toolchain/list-enabled', {});
}

/**
 * 工具链引用关系（被哪些服务编排引用，防误删）
 */
interface ToolchainUsage {
  toolchainId: Id;
  services: { serviceId: Id; serviceName: string }[];
}

/**
 * 批量重探单条结果（失败时 version 保持旧值，error 给出原因）
 */
interface ToolchainReProbeResult {
  id: Id | null;
  name: string | null;
  ok: boolean;
  version: string | null;
  error: string | null;
}

/**
 * 全部工具链的引用关系
 */
export function toolchainUsage() {
  return http.post<ToolchainUsage[]>('/toolchain/usage', {});
}

/**
 * 批量重新探测全部启用中的工具链（并发 4，含最近探测时间回填）
 */
export function reProbeAllToolchains() {
  return http.post<ToolchainReProbeResult[]>('/toolchain/re-probe-all', {});
}

/**
 * 基础环境项（Git / Docker / Docker Compose / Git Bash 等运行时工具的安装状态）
 */
export interface BaseEnvItem {
  key: string; // git / docker / compose / gitbash
  os: string; // windows / linux / macos / unknown
  installed: boolean;
  version: string | null;
  daemonOk: boolean | null; // 仅 docker 有意义
  installable: boolean;
  installCommand: string | null;
  guideCommand: string | null;
  guideUrl: string | null;
}

/**
 * 基础环境一键安装状态（安装为后台异步执行，需轮询）
 */
interface BaseEnvStatus {
  key: string;
  status: 'idle' | 'running' | 'success' | 'failed';
  message: string | null;
}

/**
 * 基础环境探测（serverId 为真实机器 id：平台本机直接探测，构建机经 SSH）
 */
export function detectBaseEnv(data: { serverId?: Id | null }) {
  return http.post<BaseEnvItem[]>('/toolchain/base-env/detect', data);
}

/**
 * 基础环境一键安装（仅平台本机，后台异步执行，发起后轮询状态）
 */
export function installBaseEnv(data: { key: string }) {
  return http.post<BaseEnvStatus>('/toolchain/base-env/install', data);
}

/**
 * 基础环境一键安装状态查询
 */
export function baseEnvInstallStatus(data: { key: string }) {
  return http.post<BaseEnvStatus>('/toolchain/base-env/install-status', data);
}

/**
 * 基础环境整机探测结果（一台机器；error 非空时 items 为空，表示 SSH 不可达等探测失败）
 */
export interface BaseEnvMachine {
  serverId: Id | null; // 真实服务器 id（平台本机即 is_local=1 记录的真实 id）
  serverName: string;
  isLocal: boolean;
  inContainer: boolean | null; // 平台运行在容器内时「平台本机」探测的是容器内环境
  os: string;
  error: string | null;
  items: BaseEnvItem[];
}

/**
 * 基础环境全机探测（平台本机 + 启用中的构建机，健康卡片总览用）
 */
export function detectBaseEnvAll() {
  return http.post<BaseEnvMachine[]>('/toolchain/base-env/detect-all', {});
}
