import { ref } from 'vue';

/**
 * 表格列元信息
 */
export interface ColumnMeta {
  key: string; // 列唯一标识（与模板 v-if 判定对应）
  title: string; // 已翻译的列标题
  defaultVisible?: boolean; // 默认是否显示，缺省为 true
  width?: number; // 默认列宽（像素），供列宽记忆回退
}

/**
 * 表格列显隐配置（localStorage 持久化）
 *
 * 各列表页传入列元信息与存储 key，返回 isVisible/toggle/reset 供设置组件与
 * a-table-column 的 v-if 使用。仅持久化“隐藏列”集合与自定义列宽，避免默认
 * 列变更时脏数据。
 */
export function useTableColumns(storageKey: string, columns: ColumnMeta[]) {
  const allKeys = columns.map((c) => c.key);
  const defaultHidden = columns.filter((c) => c.defaultVisible === false).map((c) => c.key);

  const load = (): string[] => {
    try {
      const raw = localStorage.getItem(storageKey);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (Array.isArray(parsed)) {return parsed.filter((k) => allKeys.includes(k));}
      }
    } catch {
      // 解析失败回退默认
    }
    return [...defaultHidden];
  };

  const hidden = ref<string[]>(load());

  const persist = () => {
    localStorage.setItem(storageKey, JSON.stringify(hidden.value));
  };

  // 自定义列宽（仅存被用户调整过的列）
  const widthsKey = `${storageKey}.widths`;

  const loadWidths = (): Record<string, number> => {
    try {
      const raw = localStorage.getItem(widthsKey);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
          const valid: Record<string, number> = {};
          allKeys.forEach((k) => {
            const v = parsed[k];
            if (typeof v === 'number' && Number.isFinite(v) && v > 0) {valid[k] = v;}
          });
          return valid;
        }
      }
    } catch {
      // 解析失败回退默认
    }
    return {};
  };

  const widths = ref<Record<string, number>>(loadWidths());

  const persistWidths = () => {
    localStorage.setItem(widthsKey, JSON.stringify(widths.value));
  };

  const isVisible = (key: string): boolean => !hidden.value.includes(key);

  const toggle = (key: string) => {
    const set = new Set(hidden.value);
    if (set.has(key)) {set.delete(key);}
    else {set.add(key);}
    hidden.value = [...set];
    persist();
  };

  // 有效列宽：自定义优先，其次元信息默认宽度
  const getWidth = (key: string): number | undefined =>
    widths.value[key] ?? columns.find((c) => c.key === key)?.width;

  const setWidth = (key: string, width?: number) => {
    const next = { ...widths.value };
    if (width && width > 0) {next[key] = width;}
    else {delete next[key];}
    widths.value = next;
    persistWidths();
  };

  const reset = () => {
    hidden.value = [...defaultHidden];
    widths.value = {};
    persist();
    persistWidths();
  };

  return { columns, hidden, widths, isVisible, toggle, reset, getWidth, setWidth };
}

export default useTableColumns;
