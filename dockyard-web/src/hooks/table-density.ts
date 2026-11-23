
import { ref } from 'vue';

/**
 * 全局表格密度（localStorage 持久化）
 *
 * 模块级单例 ref：所有列表页共享同一密度设置，任一页面修改即时生效。
 * 取值与 a-table 的 size 对齐（mini/small/medium/large），默认 medium。
 */
export type TableDensity = 'mini' | 'small' | 'medium' | 'large';

const DENSITY_KEY = 'table.density';
const DENSITIES: TableDensity[] = ['mini', 'small', 'medium', 'large'];

const load = (): TableDensity => {
  try {
    const raw = localStorage.getItem(DENSITY_KEY);
    if (raw && DENSITIES.includes(raw as TableDensity)) {return raw as TableDensity;}
  } catch {
    // 解析失败回退默认
  }
  return 'medium';
};

const density = ref<TableDensity>(load());

export function useTableDensity() {
  const setSize = (size: TableDensity) => {
    density.value = size;
    try {
      localStorage.setItem(DENSITY_KEY, size);
    } catch {
      // 写入失败忽略，仅当前会话生效
    }
  };
  return { size: density, setSize };
}

export default useTableDensity;
