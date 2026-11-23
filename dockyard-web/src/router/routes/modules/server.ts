import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

const SERVER: AppRouteRecordRaw = {
  path: '/server',
  name: 'server',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.server',
    requiresAuth: true,
    icon: 'icon-cloud',
    order: 1,
  },
  children: [
    {
      path: 'list',
      name: 'serverList',
      component: () => import('@/views/server/list.vue'),
      meta: {
        locale: 'menu.server.list',
        requiresAuth: true,
        permissions: ['server:view'],
      },
    },
    {
      // 构建环境（原独立一级菜单收敛至此）：工具链 + 基础环境双 tab
      path: 'toolchain',
      name: 'toolchainList',
      component: () => import('@/views/toolchain/list.vue'),
      meta: {
        locale: 'menu.server.toolchain',
        requiresAuth: true,
        permissions: ['toolchain:view'],
      },
    },
    {
      // 凭据管理（原独立一级菜单收敛至此）：与服务器 SSH 强相关，保持全员可见
      path: 'credential',
      name: 'credentialList',
      component: () => import('@/views/credential/list.vue'),
      meta: {
        locale: 'menu.server.credential',
        requiresAuth: true,
        permissions: ['credential:view'],
      },
    },
    // 旧路径兼容重定向（收藏链接），不进菜单
    {
      path: '/toolchain/:pathMatch(.*)*',
      name: 'toolchainRedirect',
      redirect: '/server/toolchain',
      meta: { requiresAuth: true, hideInMenu: true },
    },
    {
      path: '/credential/:pathMatch(.*)*',
      name: 'credentialRedirect',
      redirect: '/server/credential',
      meta: { requiresAuth: true, hideInMenu: true },
    },
  ],
};

export default SERVER;
