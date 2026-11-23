import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

/**
 * 关于（一级菜单直达，hideChildrenInMenu 折叠子级）：平台简介、功能矩阵、架构与运行信息
 */
const ABOUT: AppRouteRecordRaw = {
  path: '/about',
  name: 'about',
  component: DEFAULT_LAYOUT,
  redirect: '/about/index',
  meta: {
    locale: 'menu.about',
    requiresAuth: true,
    icon: 'icon-info-circle',
    order: 9,
    hideChildrenInMenu: true,
  },
  children: [
    {
      path: 'index',
      name: 'aboutIndex',
      component: () => import('@/views/about/index.vue'),
      meta: {
        locale: 'menu.about',
        requiresAuth: true,
      },
    },
  ],
};

export default ABOUT;
