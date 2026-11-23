import type { AppRouteRecordRaw } from './routes/types';

/** meta.order 缺省时沿用父级：叶子不写 order，排序键必须继承所属一级菜单，否则退化成声明顺序 */
function resolveOrder(order: unknown, fallback: number): number {
  if (order === undefined || order === null) {
    return fallback;
  }
  const value = Number(order);
  return Number.isNaN(value) ? fallback : value;
}

/**
 * 查找第一个可访问的菜单页面（静态路由，按 meta.order 排序）
 *
 * 必须按权限点过滤：登录后落到固定首页会让缺少该页权限点（如 deploy:view）的账号
 * 一进系统就吃 403，这里改为直接落到第一个有权限的页面。
 */
export function findFirstMenu(
  menus: AppRouteRecordRaw[],
  canAccess: (route: AppRouteRecordRaw) => boolean
): AppRouteRecordRaw | null {
  const leafMenus: { route: AppRouteRecordRaw; order: number }[] = [];

  const collect = (routeList: AppRouteRecordRaw[], parentOrder: number) => {
    for (const menu of routeList) {
      const order = resolveOrder(menu.meta?.order, parentOrder);
      const visibleChildren = (menu.children || []).filter(
        (child) => child.meta?.hideInMenu !== true && canAccess(child)
      );
      if (menu.children?.length) {
        // 带子路由的节点只是布局容器，本身不可停留：继续下钻；
        // 子路由全被权限过滤掉时整个节点跳过，不能回退成父级（会渲染空白布局）
        collect(visibleChildren, order);
      } else if (menu.meta?.hideInMenu !== true && canAccess(menu)) {
        leafMenus.push({ route: menu, order });
      }
    }
  };

  collect(menus, Number.MAX_SAFE_INTEGER);
  if (leafMenus.length === 0) {
    return null;
  }

  leafMenus.sort((a, b) => a.order - b.order);
  return leafMenus[0].route;
}
