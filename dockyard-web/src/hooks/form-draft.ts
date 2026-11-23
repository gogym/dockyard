import { ref, watch, type WatchStopHandle } from 'vue';

/**
 * 表单草稿（localStorage 防丢失）
 *
 * 复杂表单（如服务编排）在编辑过程中按防抖写入 localStorage，中途关闭再进入
 * 可提示恢复；提交成功后清除草稿。以 attach(key) 绑定当前编辑对象，key 需按
 * 新增/编辑区分（如 service.create、service.edit.12），避免草稿互相覆盖。
 */
interface FormDraftOptions {
  /** 防抖写入延迟（ms），默认 800 */
  delay?: number;
  /** localStorage key 前缀，默认 formDraft. */
  prefix?: string;
}

export function useFormDraft<T extends object>(
  model: T,
  options?: FormDraftOptions
) {
  const delay = options?.delay ?? 800;
  const prefix = options?.prefix ?? 'formDraft.';

  const hasDraft = ref(false);
  let currentKey = '';
  let timer: number | undefined;
  let dirty = false;
  let stopWatch: WatchStopHandle | undefined;

  const fullKey = () => `${prefix}${currentKey}`;

  const readDraft = (): Partial<T> | null => {
    if (!currentKey) {
      return null;
    }
    try {
      const raw = localStorage.getItem(fullKey());
      return raw ? (JSON.parse(raw) as Partial<T>) : null;
    } catch {
      return null;
    }
  };

  const writeNow = () => {
    if (!currentKey || !dirty) {
      return;
    }
    try {
      localStorage.setItem(fullKey(), JSON.stringify(model));
    } catch {
      // 存储不可用时静默降级
    }
  };

  /** 防抖写入：仅在内容变化后触发 */
  const persist = () => {
    if (!currentKey) {
      return;
    }
    dirty = true;
    hasDraft.value = true;
    if (timer) {
      window.clearTimeout(timer);
    }
    timer = window.setTimeout(() => {
      timer = undefined;
      writeNow();
    }, delay);
  };

  /** 清除当前草稿（提交成功 / 用户主动丢弃） */
  const clear = () => {
    if (timer) {
      window.clearTimeout(timer);
      timer = undefined;
    }
    if (currentKey) {
      localStorage.removeItem(fullKey());
    }
    dirty = false;
    hasDraft.value = false;
  };

  /** 停止监听并落盘未写入的改动（关闭抽屉时调用，保留草稿供下次恢复） */
  const detach = () => {
    if (timer) {
      window.clearTimeout(timer);
      timer = undefined;
      writeNow();
    }
    if (stopWatch) {
      stopWatch();
      stopWatch = undefined;
    }
  };

  /**
   * 绑定草稿 key 并开始监听表单变化
   * @returns 已存在的草稿内容（无则 null），供界面提示恢复
   */
  const attach = (key: string): Partial<T> | null => {
    detach();
    currentKey = key;
    dirty = false;
    const draft = readDraft();
    hasDraft.value = !!draft;
    stopWatch = watch(model, persist, { deep: true });
    return draft;
  };

  /** 用草稿内容覆盖当前表单 */
  const restore = (draft: Partial<T> | null) => {
    if (draft) {
      Object.assign(model, draft);
    }
    hasDraft.value = false;
  };

  return { hasDraft, attach, detach, clear, restore, readDraft };
}

export default useFormDraft;
