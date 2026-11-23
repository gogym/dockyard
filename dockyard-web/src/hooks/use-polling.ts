import { onUnmounted, ref, watch } from 'vue';
import { useDocumentVisibility } from '@vueuse/core';

interface UsePollingOptions {
  /** 轮询间隔（毫秒） */
  intervalMs: number;
  /** 挂载后是否自动开始轮询（默认 false，由组件显式 start，便于条件启动） */
  autoStart?: boolean;
}

/**
 * 统一轮询 hook：
 * - 页面隐藏（useDocumentVisibility / visibilitychange）时暂停计时器，回前台自动恢复：
 *   后台标签页无新鲜度需求，停止可省请求并避免回到前台瞬间的补发风暴
 * - 上一轮任务未完成时跳过本轮触发（慢接口下不叠加并发请求）
 * - 组件卸载自动清理
 * 提供 start/stop/pause/resume/refresh，语义收敛在这一处，替代散落的 setInterval。
 */
export function usePolling(
  task: () => void | Promise<unknown>,
  options: UsePollingOptions
) {
  /** 轮询是否处于激活态（pause/页面隐藏不影响该标记） */
  const isRunning = ref(false);
  const isPaused = ref(false);

  let timer: ReturnType<typeof setInterval> | null = null;
  let inFlight = false;

  // 只实例化一次：在 start/resume 等事件回调里重复调用 composable 会叠加监听器
  const visibility = useDocumentVisibility();

  const runOnce = async () => {
    if (inFlight) {
      return;
    }
    inFlight = true;
    try {
      await task();
    } finally {
      inFlight = false;
    }
  };

  const stopTimer = () => {
    if (timer !== null) {
      clearInterval(timer);
      timer = null;
    }
  };

  const startTimer = () => {
    stopTimer();
    timer = setInterval(runOnce, options.intervalMs);
  };

  const start = () => {
    isRunning.value = true;
    isPaused.value = false;
    if (visibility.value !== 'hidden') {
      startTimer();
    }
  };

  const stop = () => {
    isRunning.value = false;
    isPaused.value = false;
    stopTimer();
  };

  /** 暂停但保留激活态（如弹窗打开期间），resume 后恢复 */
  const pause = () => {
    isPaused.value = true;
    stopTimer();
  };

  const resume = () => {
    if (!isRunning.value || !isPaused.value) {
      return;
    }
    isPaused.value = false;
    if (visibility.value !== 'hidden') {
      startTimer();
    }
  };

  /** 立即触发一次（不等下个间隔），如操作后主动刷新 */
  const refresh = () => runOnce();

  watch(visibility, (value) => {
    if (!isRunning.value || isPaused.value) {
      return;
    }
    if (value === 'hidden') {
      stopTimer();
    } else {
      startTimer();
    }
  });

  if (options.autoStart) {
    start();
  }
  onUnmounted(stopTimer);

  return { isRunning, isPaused, start, stop, pause, resume, refresh };
}
