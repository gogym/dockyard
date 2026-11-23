import { describe, expect, it } from 'vitest';
import type { RouteMeta } from 'vue-router';
import type { AppRouteRecordRaw } from './routes/types';
import { findFirstMenu } from './first-menu';

function node(
  name: string,
  meta: Partial<RouteMeta>,
  children?: AppRouteRecordRaw[]
): AppRouteRecordRaw {
  return { path: `/${name}`, name, meta: meta as RouteMeta, children };
}

/** 一级菜单（布局容器）+ 两个叶子：总览 order 0、服务器 order 1 */
function menuTree() {
  return [
    node('dashboard', { order: 0 }, [
      node('workplace', { requiresAuth: true, permissions: ['deploy:view'] }),
    ]),
    node('server', { order: 1 }, [
      node('serverList', { requiresAuth: true, permissions: ['server:view'] }),
      node('toolchain', {
        requiresAuth: true,
        permissions: ['toolchain:view'],
      }),
    ]),
  ];
}

/** 与 hooks/permission 同语义：命中其一即可访问，未声明权限点不限制 */
function accessWith(granted: string[]) {
  return (route: AppRouteRecordRaw) => {
    const required = (route.meta?.permissions as string[]) || [];
    return required.length === 0 || required.some((p) => granted.includes(p));
  };
}

describe('findFirstMenu', () => {
  it('落在 order 最小的一级菜单下，而不是声明顺序', () => {
    const first = findFirstMenu(
      menuTree().reverse(),
      accessWith(['deploy:view'])
    );
    expect(first?.name).toBe('workplace');
  });

  it('跳过无权限的叶子，落到第一个有权限的页面', () => {
    const first = findFirstMenu(menuTree(), accessWith(['server:view']));
    expect(first?.name).toBe('serverList');
  });

  it('同一模块内按叶子自身的 order 优先', () => {
    const menus = [
      node('server', { order: 1 }, [
        node('toolchain', { order: 5, permissions: ['toolchain:view'] }),
        node('serverList', { order: 2, permissions: ['server:view'] }),
      ]),
    ];
    expect(
      findFirstMenu(menus, accessWith(['server:view', 'toolchain:view']))?.name
    ).toBe('serverList');
  });

  it('子路由全部无权限时不返回布局父节点', () => {
    const menus = [
      node('dashboard', { order: 0 }, [
        node('workplace', { permissions: ['deploy:view'] }),
      ]),
      node('server', { order: 1 }, [
        node('serverList', { permissions: ['server:view'] }),
      ]),
    ];
    expect(findFirstMenu(menus, accessWith(['server:view']))?.name).toBe(
      'serverList'
    );
    // 只剩无权限模块时，父节点（只挂布局，渲染出来是空白页）绝不能当落地页
    const onlyDenied = [menus[0]];
    expect(findFirstMenu(onlyDenied, accessWith(['nothing:view']))).toBeNull();
  });

  it('hideInMenu 的页面不参与落地页选择', () => {
    const menus = [
      node('dashboard', { order: 0 }, [
        node('workplace', { hideInMenu: true, permissions: ['deploy:view'] }),
        node('list', { permissions: ['deploy:view'] }),
      ]),
    ];
    expect(findFirstMenu(menus, accessWith(['deploy:view']))?.name).toBe(
      'list'
    );
  });

  it('没有任何菜单时返回 null', () => {
    expect(findFirstMenu([], accessWith(['deploy:view']))).toBeNull();
  });
});
