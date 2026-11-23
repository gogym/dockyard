import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

/**
 * 个人中心（不在左侧菜单显示，从用户下拉进入）
 */
const ACCOUNT: AppRouteRecordRaw = {
  path: '/account',
  name: 'account',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.account',
    requiresAuth: true,
    hideInMenu: true,
    icon: 'icon-user',
  },
  children: [
    {
      path: 'token',
      name: 'accountToken',
      component: () => import('@/views/account/token/index.vue'),
      meta: {
        locale: 'menu.account.token',
        requiresAuth: true,
        hideInMenu: true,
      },
    },
  ],
};

export default ACCOUNT;
