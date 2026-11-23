import { watch } from 'vue';

const PREFIX = 'dy-query:';

interface PersistOptions {
  /** 是否启用持久化，默认 true。深链进入（带 route.query）时应关闭，避免覆盖 URL 条件 */
  enabled?: boolean;
  /** 从存储恢复后的回调（如依据时间戳重建 range-picker 值） */
  onRestored?: () => void;
}

/**
 * 列表筛选条件持久化：写入 sessionStorage，切换标签页/返回时自动恢复。
 * 仅持久化传入的 query 对象，不持久化 total 等派生数据。
 */
export default function useQueryPersist<T extends object>(
  key: string,
  source: T,
  options: PersistOptions = {}
): void {
  const { enabled = true, onRestored } = options;
  if (!enabled) {return;}

  const storageKey = PREFIX + key;

  // 恢复上次条件
  try {
    const raw = sessionStorage.getItem(storageKey);
    if (raw) {
      Object.assign(source, JSON.parse(raw));
      onRestored?.();
    }
  } catch {
    // 解析失败则忽略，使用默认条件
  }

  // 条件变化即持久化
  watch(
    source,
    (val) => {
      try {
        sessionStorage.setItem(storageKey, JSON.stringify(val));
      } catch {
        // 存储异常（如隐私模式）忽略
      }
    },
    { deep: true }
  );
}
