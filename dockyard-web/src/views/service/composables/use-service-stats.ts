import { ref } from 'vue';
import { pageTasks, type TaskItem } from '@/api/deploy';

/**
 * 服务近期任务统计：卡片视图与服务详情抽屉共用
 */

interface ServiceStat {
  total: number;
  success: number;
  failed: number;
  last?: TaskItem;
}

/** 拉取最近任务一次性聚合出每个服务的成功率/总数/最近一次结果 */
export default function useServiceStats() {
  const stats = ref<Record<string, ServiceStat>>({});
  const loading = ref(false);

  const load = async () => {
    loading.value = true;
    try {
      const res = await pageTasks({ pageNum: 1, pageSize: 300 });
      const list = res.data?.list || [];
      const map: Record<string, ServiceStat> = {};
      list.forEach((task) => {
        const key = task.serviceName;
        if (!map[key]) {
          map[key] = { total: 0, success: 0, failed: 0 };
        }
        const stat = map[key];
        stat.total += 1;
        if (task.status === 'success') {
          stat.success += 1;
        } else if (task.status === 'failed') {
          stat.failed += 1;
        }
        // 列表按创建时间倒序，首条即最近一次
        if (!stat.last) {
          stat.last = task;
        }
      });
      stats.value = map;
    } catch {
      stats.value = {};
    } finally {
      loading.value = false;
    }
  };

  const statOf = (name: string): ServiceStat | undefined => stats.value[name];
  const hasStat = (name: string): boolean => {
    const stat = stats.value[name];
    return !!stat && stat.success + stat.failed > 0;
  };
  /** 成功率：仅统计已结束（成功/失败）任务 */
  const successRateOf = (name: string): number => {
    const stat = stats.value[name];
    if (!stat) {
      return 0;
    }
    const finished = stat.success + stat.failed;
    return finished ? Math.round((stat.success / finished) * 1000) / 10 : 0;
  };
  const lastStatusOf = (name: string): string =>
    stats.value[name]?.last?.status || '';

  return { stats, loading, load, statOf, hasStat, successRateOf, lastStatusOf };
}

// 成功率配色分级与耗时格式化的实现收敛于 @/utils，此处转发导出以保持既有导入路径
export { formatCost, rateClass } from '@/utils';
