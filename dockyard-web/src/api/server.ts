import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * 分页响应结构（对应后端 PageInfo）
 */
export interface PageResult<T> {
  pageNum: number;
  pageSize: number;
  total: number;
  totalPages: number;
  list: T[];
  hasNextPage: boolean;
  hasPreviousPage: boolean;
}

/**
 * 服务器信息
 */
export interface ServerItem {
  id: Id;
  name: string;
  host: string;
  sshPort: number;
  sshUser: string;
  authType: string; // password / private_key
  role: string; // target 仅部署 / builder 仅构建 / both 两者
  isLocal: number; // 平台本机记录：1 是 0 否（用户主动添加后产生，有真实 id；本机执行不经 SSH）
  credentialMasked: string; // 凭据脱敏展示
  remark: string;
  status: number; // 1 启用 0 停用
  envId: Id | null; // 归属环境（null 未纳管环境维度）
  envName: string | null;
  /** 本机出网代理（http://host:port，不含凭据），空=直连；源码检出走这台机器的代理 */
  gitProxy?: string | null;
  createdAt: string;
  updatedAt: string;
}

/**
 * 服务器用途口径（与后端 DeployServerManager.normalizeRole/isTargetable/isBuildable 同语义）：
 * 所有「能不能当部署目标 / 能不能当构建机」的下拉过滤都走这两个函数，避免各页面各写一份 role 判断
 * 而漏掉某种取值。空值/非法值按 target 处理（存量数据没有 role 字段，历史机器都是部署目标）。
 * 注：这里只看用途，启用状态（status）由调用方的列表来源决定
 */
function normalizeRole(role?: string | null): string {
  return role === 'builder' || role === 'both' ? role : 'target';
}

/** 是否可作为部署目标（用途为仅部署或两者） */
export function isTargetServer(srv?: ServerItem | null): boolean {
  if (!srv) {
    return false;
  }
  const role = normalizeRole(srv.role);
  return role === 'target' || role === 'both';
}

/** 是否可作为构建机（用途为仅构建或两者；平台本机内置记录通常是 builder） */
export function isBuilderServer(srv?: ServerItem | null): boolean {
  if (!srv) {
    return false;
  }
  const role = normalizeRole(srv.role);
  return role === 'builder' || role === 'both';
}

/**
 * 服务器列表查询
 */
interface ServerQuery {
  name?: string;
  host?: string;
  status?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 服务器保存请求（编辑时 credential 传空表示不修改）
 */
export interface ServerSaveData {
  id?: Id;
  name: string;
  host: string;
  sshPort: number;
  sshUser: string;
  authType: string;
  role: string; // target / builder / both
  credential: string;
  remark?: string;
  status: number;
  envId?: Id | null; // 归属环境，空表示未纳管环境维度
  /** 本机出网代理，空=直连（不支持带认证的代理） */
  gitProxy?: string | null;
}

/**
 * 分页查询服务器
 */
export function pageServers(data: ServerQuery) {
  return http.post<PageResult<ServerItem>>('/server/page', data);
}

/**
 * 保存（新增/编辑）服务器
 */
export function saveServer(data: ServerSaveData) {
  return http.post<ServerItem>('/server/save', data);
}

/**
 * 删除服务器
 */
export function deleteServer(id: Id) {
  return http.post<void>('/server/delete', { id });
}

/**
 * SSH 连通性测试（按已保存服务器 ID）
 */
export function testSsh(id: Id) {
  return http.post<Record<string, any>>('/server/test-ssh', { id });
}

/**
 * SSH 连通性测试请求（按表单参数直接测试，无需先保存）
 */
interface ServerTestData {
  /** 编辑时的服务器 ID：凭据留空表示沿用已存凭据，后端仅用它取回凭据，连接参数一律按本请求 */
  id?: Id;
  host: string;
  sshPort: number;
  sshUser: string;
  authType: string;
  credential: string;
}

/**
 * SSH 连通性测试（按表单参数，用于新增/编辑抽屉）
 */
export function testSshByParams(data: ServerTestData) {
  return http.post<Record<string, any>>('/server/test-ssh-params', data);
}

/**
 * 宿主机构建环境检测项（部署管理系统所在服务器，非 SSH 远程）
 */
export interface HostEnvItem {
  installed: boolean;
  version: string | null;
}

/**
 * 宿主机构建环境检测（docker / dockerCompose / git）
 */
export function checkHostEnv(serverId?: Id | null) {
  // serverId 为空 = 平台本机（后端对本机记录同样走本机分支），远程经 SSH 执行同套版本命令
  return http.post<Record<string, HostEnvItem>>('/server/host/check-env', {
    serverId,
  });
}

/**
 * 平台本机探测结果（主机信息 + 候选内网 IP，供新增抽屉“平台本机”类型选取）
 */
export interface LocalDetectInfo {
  hostname: string;
  os: string;
  ips: string[]; // 非回环 IPv4（内网地址优先）
  exists: boolean; // 是否已有平台本机记录（存在时禁用创建）
  inContainer: boolean; // 平台是否运行于容器内（容器内时「本机」=容器环境）
}

/**
 * 平台本机创建请求（host 由探测候选中选取，也可指定 127.0.0.1）
 */
interface LocalServerSaveData {
  name: string;
  host: string;
  role?: string; // target / builder / both（默认 builder）
  remark?: string;
  status?: number;
  envId?: Id | null; // 归属环境，空表示未纳管环境维度
  /** 平台主机出网代理：除源码拉取外，还作用于平台进程内的仓库浏览（JGit） */
  gitProxy?: string | null;
}

/**
 * 平台本机探测（主机名/OS/候选内网 IP）
 */
export function detectLocal() {
  return http.post<LocalDetectInfo>('/server/local/detect', {});
}

/**
 * 添加平台本机记录
 */
export function saveLocalServer(data: LocalServerSaveData) {
  return http.post<ServerItem>('/server/local/save', data);
}

/**
 * 重新探测平台本机（环境变更后刷新 host 与探测备注，仅本机记录）
 */
export function rediscoverLocal(data: { id: Id; host: string }) {
  return http.post<ServerItem>('/server/local/rediscover', data);
}

/**
 * 服务器删除前引用检查结果（引用它的服务与归属的工具链，供确认框提示，不阻塞删除）
 */
interface ServerDeleteCheckInfo {
  serviceCount: number; // 引用该服务器的服务数量（构建机/默认部署目标）
  serviceNames: string[]; // 引用该服务器的服务名称列表
  toolchainCount: number; // 归属该服务器的工具链数量
}

/**
 * 删除前引用检查（删除确认框展示警告用）
 */
export function checkServerDelete(id: Id) {
  return http.post<ServerDeleteCheckInfo>('/server/delete-check', { id });
}
