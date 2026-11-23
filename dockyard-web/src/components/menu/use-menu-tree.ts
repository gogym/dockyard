import { computed } from 'vue';
import { RouteRecordRaw, RouteRecordNormalized } from 'vue-router';
import usePermission from '@/hooks/permission';
import appClientMenus from '@/router/app-menus';

type MenuRoute = (typeof appClientMenus)[number];

/**
 * 只复制树结构本身：app-menus 已把 component 剔掉，travel() 又只重写 children、
 * 全程只读 meta，所以不需要深拷贝。
 * 原来是 lodash.cloneDeep——为了这一个函数把整包 lodash 打进了产物。
 */
function cloneRoutes(routes: MenuRoute[]): MenuRoute[] {
  return routes.map((route) => ({
    ...route,
    children: route.children
      ? cloneRoutes(route.children as MenuRoute[])
      : route.children,
  }));
}

export default function useMenuTree() {
  const permission = usePermission();
  const menuTree = computed(() => {
    const copyRouter = cloneRoutes(appClientMenus) as RouteRecordNormalized[];
    copyRouter.sort((a: RouteRecordNormalized, b: RouteRecordNormalized) => {
      return (a.meta.order || 0) - (b.meta.order || 0);
    });
    function travel(_routes: RouteRecordRaw[], layer: number) {
      if (!_routes) {
        return null;
      }

      const collector: any = _routes.map((element) => {
        // no access
        if (!permission.accessRouter(element)) {
          return null;
        }

        // leaf node
        if (element.meta?.hideChildrenInMenu || !element.children) {
          element.children = [];
          return element;
        }

        // route filter hideInMenu true
        element.children = element.children.filter(
          (x) => x.meta?.hideInMenu !== true
        );

        // Associated child node
        const subItem = travel(element.children, layer + 1);

        if (subItem.length) {
          element.children = subItem;
          return element;
        }
        // the else logic
        if (layer > 1) {
          element.children = subItem;
          return element;
        }

        if (element.meta?.hideInMenu === false) {
          return element;
        }

        return null;
      });
      return collector.filter(Boolean);
    }
    return travel(copyRouter, 0);
  });

  return {
    menuTree,
  };
}
