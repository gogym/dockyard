import { http } from '@/utils/http';
import type { RequestConfig } from '@/utils/http';
import { getToken } from '@/utils/auth';
import type { PageResult } from './server';
import type { Id } from './id';

/**
 * 任务步骤状态（步骤条进度/历史回放数据源）
 */
export interface TaskStep {
  stepNo: number;
  name: string;
  type: string;
  status: 'pending' | 'running' | 'success' | 'failed' | 'skipped';
  errorMsg: string;
  startTime: string;
  endTime: string;
  logStartLine: number; // 该步骤首行日志行号（点击步骤跳转用）
  logEndLine: number; // 该步骤末行日志行号
}

/**
 * 部署任务信息
 */
export interface TaskItem {
  id: Id;
  serverId: Id;
  serverName: string;
  serviceId: Id;
  serviceName: string;
  action: string; // update / restart / stop / start
  deployTag: string;
  profile: string;
  jvmOpts: string;
  triggerType: string; // manual / rollback / webhook / cron / retry
  triggerBy: string;
  status: string; // pending / awaiting_approval / running / success / failed / canceled
  errorMsg: string;
  envId?: Id | null; // 归属环境（null 未纳管环境维度）
  envName?: string | null;
  retryFromTaskId?: Id; // 断点续跑来源任务
  startTime: string;
  endTime: string;
  costMs: number;
  createdAt: string;
  steps?: TaskStep[]; // detail/create 返回全部；page 仅返回活跃（pending/running/awaiting_approval）与失败任务的步骤，供行内进度与失败根因展示
}

/**
 * 任务日志行
 */
export interface TaskLogLine {
  taskId: Id;
  lineNo: number;
  content: string;
  stepNo: number; // 日志归属步骤序号（0=步骤区间外，如任务头尾）
  logTime: string;
}

/**
 * 发起部署请求
 */
interface DeployCreateData {
  serverId: Id;
  serviceIds: Id[];
  action: string;
  deployTag: string;
  profile?: string;
  jvmOpts?: string;
  /** 分支/标签覆盖（非空时替换 git_checkout 步骤的 branch；仅单服务 update 时可指定） */
  branch?: string;
}

/**
 * 任务列表查询
 */
interface TaskQuery {
  serverId?: Id;
  serviceId?: Id;
  envId?: Id; // 环境筛选：>0 指定环境，0 仅未纳管任务
  serviceName?: string;
  status?: string;
  triggerType?: string;
  beginTime?: number;
  endTime?: number;
  pageNum: number;
  pageSize: number;
}

/**
 * 发起部署（多服务批量创建任务）
 */
export function createDeploy(data: DeployCreateData) {
  return http.post<TaskItem[]>('/deploy/create', data);
}

/**
 * 一键回滚（deployTag 为空时自动取最近一次成功版本）
 */
export function rollbackDeploy(
  serverId: Id,
  serviceId: Id,
  deployTag?: string
) {
  return http.post<TaskItem>('/deploy/rollback', {
    serverId,
    serviceId,
    deployTag,
  });
}

/**
 * 分页查询任务
 * @param config 透传请求配置（轮询静默 showError:false / 翻页取消在途 requestKey）
 */
export function pageTasks(data: TaskQuery, config?: RequestConfig) {
  return http.post<PageResult<TaskItem>>('/deploy/page', data, config);
}

/**
 * 近 N 天趋势点（N 由统计时间窗决定）
 */
interface TrendPoint {
  date: string; // yyyy-MM-dd
  success: number;
  failed: number;
}

/**
 * 失败服务统计
 */
interface FailedServiceStat {
  serviceName: string;
  failed: number;
}

/**
 * 工作台统计概览
 */
export interface DeployStats {
  todayTotal: number;
  todaySuccess: number;
  todayFailed: number;
  active: number; // 执行中 + 等待中
  pendingApproval: number;
  successRate: number; // 时间窗内成功率（%）
  avgCostMs: number; // 时间窗内成功任务平均耗时（ms）
  trend: TrendPoint[];
  topFailedServices: FailedServiceStat[];
}

/**
 * 工作台统计概览（服务端聚合，不受分页/时间窗口条数限制）
 * @param days 统计时间窗天数（含今日），1=今日、7=近7天、30=近30天，默认 7
 */
export function fetchDeployStats(days = 7) {
  return http.post<DeployStats>('/deploy/stats', { days });
}

/**
 * 任务详情
 */
export function getTaskDetail(id: Id) {
  return http.post<TaskItem>('/deploy/detail', { id });
}

/**
 * 任务步骤状态列表（步骤条进度/历史回放）
 */
export function getTaskSteps(id: Id) {
  return http.post<TaskStep[]>('/deploy/steps', { id });
}

/**
 * 取消任务（仅 pending/running 可取消）
 */
export function cancelTask(id: Id) {
  return http.post<void>('/deploy/cancel', { id });
}

/**
 * 批量操作结果明细项
 */
interface BatchItem {
  id: Id;
  ok: boolean;
  reason?: string;
}

/**
 * 批量操作结果：逐个校验状态，成功/跳过计数 + 明细
 */
export interface BatchResult {
  total: number;
  success: number;
  skipped: number;
  items: BatchItem[];
}

/**
 * 批量取消任务（仅对 pending/running 生效，逐个校验状态）
 */
export function batchCancelTasks(ids: Id[]) {
  return http.post<BatchResult>('/deploy/batch-cancel', { ids });
}

/**
 * 批量审批通过（仅对 awaiting_approval 生效，逐个入队）
 */
export function batchApproveTasks(ids: Id[]) {
  return http.post<BatchResult>('/deploy/batch-approve', { ids });
}

/**
 * 断点续跑（基于失败任务步骤快照，跳过已成功步骤）
 */
export function retryTask(id: Id) {
  return http.post<TaskItem>('/deploy/retry', { id });
}

/**
 * 审批通过待审批任务
 */
export function approveTask(id: Id) {
  return http.post<TaskItem>('/deploy/approve', { id });
}

/**
 * 驳回待审批任务
 */
export function rejectTask(id: Id, reason?: string) {
  return http.post<TaskItem>('/deploy/reject', { id, reason });
}

/**
 * 部署历史版本列表（回滚下拉用）
 */
export function fetchHistoryTags(serverId: Id, serviceId: Id) {
  return http.post<string[]>('/deploy/history-tags', { serverId, serviceId });
}

/**
 * 版本时间线节点（某次成功部署的版本信息）
 */
export interface VersionTimelineItem {
  taskId: Id;
  tag: string;
  profile?: string | null;
  triggerType?: string | null;
  triggerBy?: string | null;
  endTime?: string | null;
  costMs?: number | null;
}

/**
 * 版本时间线（最近 100 次成功部署，对比/回滚入口）
 */
export function fetchVersionTimeline(serverId: Id, serviceId: Id) {
  return http.post<VersionTimelineItem[]>('/deploy/version-timeline', {
    serverId,
    serviceId,
  });
}

/**
 * 版本对比步骤快照
 */
export interface VersionStepSnapshot {
  stepNo: number;
  type: string;
  name: string;
  config: Record<string, unknown>;
  condition?: string | null;
  continueOnError?: boolean | null;
  manualConfirm?: boolean | null;
}

/**
 * 版本对比单侧快照
 */
export interface VersionSnapshot {
  taskId: Id;
  tag?: string | null;
  profile?: string | null;
  triggerType?: string | null;
  triggerBy?: string | null;
  endTime?: string | null;
  steps: VersionStepSnapshot[];
}

/**
 * 版本对比（两个任务的步骤快照差异）
 */
export function fetchVersionDiff(leftTaskId: Id, rightTaskId: Id) {
  return http.post<{ left: VersionSnapshot; right: VersionSnapshot }>(
    '/deploy/version-diff',
    {
      leftTaskId,
      rightTaskId,
    }
  );
}

/**
 * 磁盘扫描返回的单个镜像（后端 docker images/ps 结构化解析）
 */
export interface DiskImage {
  id: string;
  repository: string;
  tag: string;
  reference: string; // repository:tag，悬空为 <none>:<none>
  size: string;
  created: string;
  dangling: boolean; // 无 tag 的悬空镜像
  inUse: boolean; // 被运行中/已停止容器引用，禁止删除
}

/**
 * 磁盘扫描结果：head 执行环境说明、summary docker system df 汇总、images 可回收清单
 */
export interface DiskScanResult {
  head: string;
  summary: string;
  images: DiskImage[];
  error?: string;
}

/**
 * 清理失败明细
 */
export interface DiskCleanupFailed {
  id: string;
  reason: string;
}

/**
 * 清理结果：removed 成功删除数、failed 失败明细、output prune/缓存原始输出
 */
export interface DiskCleanupResult {
  head: string;
  removed: number;
  failed: DiskCleanupFailed[];
  output: string;
}

/**
 * 磁盘扫描（只读预览，dryRun=true）：返回可回收镜像清单，不删除、不写审计
 * @param config 透传请求配置（扫描可能耗时，调用方放宽 timeout）
 */
export function scanDisk(serverId?: Id | null, config?: RequestConfig) {
  return http.post<DiskScanResult>(
    '/deploy/disk-cleanup',
    { serverId, dryRun: true },
    config
  );
}

/**
 * 选择性磁盘清理：按勾选 imageIds 逐个 docker rmi，可选清理构建缓存 / 一键清理未使用
 * @param config 透传请求配置（清理耗时可能远超默认 30s，调用方放宽 timeout）
 */
export function cleanupImages(
  payload: {
    serverId?: Id | null;
    imageIds?: string[];
    cleanCache?: boolean;
    pruneUnused?: boolean;
  },
  config?: RequestConfig
) {
  return http.post<DiskCleanupResult>(
    '/deploy/disk-cleanup',
    { ...payload, dryRun: false },
    config
  );
}

/**
 * 增量拉取日志（fromLine 起始行号）
 */
export function fetchTaskLogs(taskId: Id, fromLine = 0) {
  return http.post<TaskLogLine[]>('/deploy/logs', { taskId, fromLine });
}

/**
 * 容器状态（docker compose ps 结构化结果）
 */
export interface ContainerStatus {
  name?: string;
  service?: string;
  state?: string; // running / exited / restarting / created / paused
  status?: string; // 附带存活时长的原始状态文案
  health?: string; // healthy / unhealthy / starting（无健康检查时为空）
  image?: string;
  ports?: string; // 端口映射，形如 0.0.0.0:8080->8080/tcp
}

/**
 * 服务容器状态查询结果
 */
export interface ServiceStatusResult {
  output: string; // 原始文本（旧版 compose 或解析失败时兜底展示）
  containers: ContainerStatus[]; // 结构化容器列表
}

/**
 * 预检检查项
 */
export interface PreflightItem {
  key: string; // server / service / conflict / ssh / docker / compose / dir / disk
  scope?: string | null; // 关联服务名，用于多项同名检查区分
  label: string; // 后端中文标签（i18n 缺失时兜底）
  passed: boolean;
  message: string;
}

/**
 * 部署前预检结果
 */
export interface PreflightResult {
  passed: boolean;
  items: PreflightItem[];
}

/**
 * 部署前预检（环境/目录/磁盘/互斥检查，只读）
 */
export function preflightDeploy(serverId: Id, serviceIds: Id[]) {
  return http.post<PreflightResult>('/deploy/preflight', {
    serverId,
    serviceIds,
  });
}

/**
 * 服务容器状态查询（在指定服务器上执行 docker compose ps）
 */
export function fetchServiceStatus(serverId: Id, serviceId: Id) {
  return http.post<ServiceStatusResult>('/deploy/service-status', {
    serverId,
    serviceId,
  });
}

/**
 * 查询指定服务器上成功部署过的服务 ID 列表（服务状态页过滤用，
 * 字符串形式避免雪花 ID 精度丢失）
 */
export function fetchDeployedServices(serverId: Id) {
  return http.post<string[]>('/deploy/deployed-services', { serverId });
}

/**
 * 容器运行日志拉取结果
 */
interface ContainerLogsResult {
  lines: string[]; // 运行日志行（docker compose logs 输出，带容器名前缀）
}

/**
 * 容器运行日志拉取（docker compose logs --tail N，覆盖服务全部容器）
 */
export function fetchContainerLogs(serverId: Id, serviceId: Id, tail = 500) {
  return http.post<ContainerLogsResult>('/deploy/container-logs', {
    serverId,
    serviceId,
    tail,
  });
}

/**
 * 建立 SSE 容器日志实时追踪连接（docker compose logs -f）
 * EventSource 无法自定义 Header，Token 通过 query 参数传递（后端拦截器已兼容）
 * 后端结束或断开时发送 end 事件；行以 JSON 字符串传输，需 JSON.parse 还原
 * 连接生命周期（重连/关闭）由 useLogStream 统一管理，本函数只负责建连与事件转发
 */
export function openContainerLogStream(
  serverId: Id,
  serviceId: Id,
  tail: number,
  handlers: {
    onLog: (line: string) => void;
    onEnd?: () => void;
    onError?: () => void;
    onOpen?: () => void;
  }
): EventSource {
  const base =
    import.meta.env.MODE === 'development'
      ? '/api'
      : import.meta.env.VITE_API_BASE_URL;
  const token = getToken() || '';
  const es = new EventSource(
    `${base}/deploy/container-logs/stream?serverId=${serverId}&serviceId=${serviceId}` +
      `&tail=${tail}&token=${encodeURIComponent(token)}`
  );
  es.onopen = () => {
    handlers.onOpen?.();
  };
  es.addEventListener('log', (e: MessageEvent) => {
    handlers.onLog(JSON.parse(e.data) as string);
  });
  es.addEventListener('end', () => {
    handlers.onEnd?.();
    es.close();
  });
  es.onerror = () => {
    // 必须先 close：EventSource 原生会无限自动重连，重连每次都把 token 拼进 URL，
    // 且连接句柄在调用方之外不可控；关闭后由 useLogStream 按退避策略决定是否重连
    es.close();
    handlers.onError?.();
  };
  return es;
}

/**
 * 建立 SSE 实时日志连接
 * EventSource 无法自定义 Header，Token 通过 query 参数传递（后端拦截器已兼容）
 * 连接生命周期（重连/关闭）由 useLogStream 统一管理，本函数只负责建连与事件转发
 */
export function openLogStream(
  taskId: Id,
  handlers: {
    onLog: (line: TaskLogLine) => void;
    onStep?: (step: TaskStep) => void;
    onEnd: (status: string) => void;
    onError?: () => void;
    onOpen?: () => void;
  }
): EventSource {
  const base =
    import.meta.env.MODE === 'development'
      ? '/api'
      : import.meta.env.VITE_API_BASE_URL;
  const token = getToken() || '';
  const es = new EventSource(
    `${base}/deploy/task/${taskId}/logs/stream?token=${encodeURIComponent(
      token
    )}`
  );
  es.onopen = () => {
    handlers.onOpen?.();
  };
  es.addEventListener('log', (e: MessageEvent) => {
    handlers.onLog(JSON.parse(e.data) as TaskLogLine);
  });
  es.addEventListener('step', (e: MessageEvent) => {
    handlers.onStep?.(JSON.parse(e.data) as TaskStep);
  });
  es.addEventListener('end', (e: MessageEvent) => {
    // 后端 end 事件携带 {"status":"success|failed|canceled"}，兼容纯文本状态
    let status = e.data;
    try {
      const payload = JSON.parse(e.data);
      if (payload && typeof payload === 'object' && payload.status) {
        status = payload.status as string;
      }
    } catch {
      // 非 JSON 时保持原始文本
    }
    handlers.onEnd(status);
    es.close();
  });
  es.onerror = () => {
    // 必须先 close：EventSource 原生会无限自动重连，重连每次都把 token 拼进 URL，
    // 且连接句柄在调用方之外不可控；关闭后由 useLogStream 按退避策略决定是否重连
    es.close();
    handlers.onError?.();
  };
  return es;
}

/**
 * 判断任务是否已结束（不可取消/不会再有新日志）
 */
export function isTaskFinished(status?: string): boolean {
  return !!status && ['success', 'failed', 'canceled'].includes(status);
}
