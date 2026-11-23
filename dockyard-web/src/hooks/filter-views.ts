import { ref, type Ref } from 'vue';

/** 视图条目必须自带名称：名称即主键（同名覆盖） */
interface FilterViewBase {
  name: string;
}

/**
 * 命名筛选视图（localStorage 持久化）
 *
 * 只管「存什么、怎么存」：条目内容泛型化，由调用方决定快照字段与应用方式，
 * 触发查询、摘要展示等与具体页面耦合的逻辑留在页面里。
 * 存储读写异常（隐私模式、脏数据）一律静默降级，筛选视图不应成为故障点。
 */
export function useFilterViews<T extends FilterViewBase>(options: {
  storageKey: string;
  /** 条目上限，超出丢弃最旧的，防膨胀（默认 20） */
  max?: number;
}) {
  const { storageKey, max = 20 } = options;

  const load = (): T[] => {
    try {
      const raw = localStorage.getItem(storageKey);
      if (!raw) {
        return [];
      }
      const parsed = JSON.parse(raw);
      // 只接受带名称的条目：脏数据（手改存储/版本变更）逐项丢弃而非整体失效
      return Array.isArray(parsed)
        ? parsed.filter((v) => v && typeof v.name === 'string')
        : [];
    } catch {
      return [];
    }
  };

  // 泛型条目的响应式类型：ref<T[]> 会被 Vue 的 UnwrapRef 递归展开而无法回写，显式断言为 Ref<T[]>
  const views = ref(load()) as Ref<T[]>;

  const persist = () => {
    try {
      localStorage.setItem(storageKey, JSON.stringify(views.value));
    } catch {
      // 存储异常（如隐私模式）忽略
    }
  };

  /** 新增或同名覆盖，新条目置顶；超出上限时丢弃最旧 */
  const upsert = (view: T) => {
    views.value = [
      view,
      ...views.value.filter((item) => item.name !== view.name),
    ].slice(0, max);
    persist();
  };

  const remove = (name: string) => {
    views.value = views.value.filter((item) => item.name !== name);
    persist();
  };

  /** 按名称取回视图快照（调用方自行应用到筛选条件）；未命中返回 undefined */
  const pick = (name: unknown): T | undefined =>
    views.value.find((item) => item.name === name);

  return { views, upsert, remove, pick };
}

export default useFilterViews;
