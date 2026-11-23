import { onUnmounted, ref } from 'vue';

/**
 * SSE 日志流连接状态：
 * idle=尚未连接；open=已连接；reconnecting=断开后自动重连中；
 * failed=重试超限已停止（UI 显示断线条 + 手动重连）；ended=后端正常结束；closed=前端主动关闭
 */
export type LogStreamStatus =
  | 'idle'
  | 'open'
  | 'reconnecting'
  | 'failed'
  | 'ended'
  | 'closed';

/** hook 注入给建连工厂的生命周期回调（业务事件仍由 api 层自行注册到 EventSource） */
interface LogStreamContext {
  onOpen: () => void;
  /** 后端 end 事件（业务流正常结束），携带 end 载荷 */
  onEnd: (payload?: unknown) => void;
  /** EventSource onerror（传输层断开）；工厂实现必须在触发前先 close 连接 */
  onError: () => void;
}

interface UseLogStreamOptions {
  /**
   * 建立一条新的 EventSource 连接；每次（重）连都会重新调用。
   * 工厂内部必须保证 onerror 时先 close 再回调 onError：
   * EventSource 原生无限自动重连会让 token 反复进 URL 且连接不可控
   */
  open: (ctx: LogStreamContext) => EventSource;
  /** 断线自动重连最大次数，超过后进入 failed 等待手动重连（默认 5） */
  maxRetries?: number;
  /** 重连基础延迟（毫秒），指数退避 base * 2^(n-1)（默认 1000） */
  baseDelayMs?: number;
  /** 业务流正常结束回调（来自后端 end 事件） */
  onEnd?: (payload?: unknown) => void;
}

/**
 * EventSource 生命周期统一封装：
 * 同一时刻至多一条连接（connect 前先关旧流，杜绝重复日志行与连接累积）、
 * onerror 显式关闭 + 指数退避重连（上限后转手动）、组件卸载自动清理。
 * 部署任务日志与容器运行日志两个抽屉共用本实现。
 */
export function useLogStream(options: UseLogStreamOptions) {
  const maxRetries = options.maxRetries ?? 5;
  const baseDelayMs = options.baseDelayMs ?? 1000;

  const status = ref<LogStreamStatus>('idle');
  /** 当前连续重连次数（onopen 成功后归零；手动 reconnect 归零） */
  const retryCount = ref(0);

  let source: EventSource | null = null;
  let retryTimer: ReturnType<typeof setTimeout> | null = null;

  const clearRetryTimer = () => {
    if (retryTimer !== null) {
      clearTimeout(retryTimer);
      retryTimer = null;
    }
  };

  const closeSource = () => {
    if (source) {
      source.close();
      source = null;
    }
  };

  const connect = () => {
    clearRetryTimer();
    // 先关旧流再建新的：重开抽屉/重连与残存连接并存会导致同一行日志被追加多次
    closeSource();
    // 重连尝试期间保持 reconnecting（onopen 确认后才翻 open），避免断线条在两次尝试间闪烁
    if (status.value !== 'reconnecting') {
      status.value = 'open';
    }
    source = options.open({
      onOpen: () => {
        retryCount.value = 0;
        status.value = 'open';
      },
      onEnd: (payload) => {
        clearRetryTimer();
        closeSource();
        status.value = 'ended';
        options.onEnd?.(payload);
      },
      onError: () => {
        // 工厂在 onerror 里已 close（阻断 EventSource 原生无限重连），此处兜底再关一次
        closeSource();
        // 主动断开后的迟到 error 不再触发重连
        if (status.value === 'closed' || status.value === 'ended') {
          return;
        }
        if (retryCount.value >= maxRetries) {
          status.value = 'failed';
          return;
        }
        retryCount.value += 1;
        status.value = 'reconnecting';
        const delay = baseDelayMs * 2 ** (retryCount.value - 1);
        retryTimer = setTimeout(() => {
          // 等待窗口内可能已被 disconnect / 重开，仅仍处于重连态才继续
          if (status.value === 'reconnecting') {
            connect();
          }
        }, delay);
      },
    });
  };

  /** 主动关闭（不再自动重连） */
  const disconnect = () => {
    clearRetryTimer();
    closeSource();
    status.value = 'closed';
  };

  /** 手动重连（断线条上的按钮入口），重置退避计数 */
  const reconnect = () => {
    retryCount.value = 0;
    connect();
  };

  onUnmounted(disconnect);

  return { status, retryCount, connect, disconnect, reconnect };
}
