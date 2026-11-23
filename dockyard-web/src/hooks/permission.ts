import type { RouteMeta } from 'vue-router';
import { useUserStore } from '@/store';

const ALL_PERMISSION = '*';

export default function usePermission() {
  const userStore = useUserStore();

  /** 是否命中所需权限点之一：未声明视为不限制；超管由后端下发 '*'，前端不再按角色编码绕过 */
  function has(required?: string[] | string): boolean {
    const points: string[] =
      typeof required === 'string' ? [required] : required || [];
    if (!points.length) {
      return true;
    }
    const permissions = userStore.permissions || [];
    return (
      permissions.includes(ALL_PERMISSION) ||
      points.some((point) => permissions.includes(point))
    );
  }

  return {
    has,
    /** 路由可访问性：公开路由放行；声明了 meta.permissions 的需命中其一 */
    accessRouter(route: { meta?: RouteMeta }) {
      if (!route.meta?.requiresAuth) {
        return true;
      }
      return has(route.meta?.permissions);
    },
  };
}
