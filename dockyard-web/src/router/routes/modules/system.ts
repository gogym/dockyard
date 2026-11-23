import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

const SYSTEM: AppRouteRecordRaw = {
  path: '/system',
  name: 'system',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.system',
    requiresAuth: true,
    icon: 'icon-settings',
    order: 7,
  },
  children: [
    {
      path: 'user',
      name: 'systemUser',
      component: () => import('@/views/system/user/index.vue'),
      meta: {
        locale: 'menu.system.user',
        requiresAuth: true,
        permissions: ['user:view'],
      },
    },
    {
      path: 'role',
      name: 'systemRole',
      component: () => import('@/views/system/role/index.vue'),
      meta: {
        locale: 'menu.system.role',
        requiresAuth: true,
        permissions: ['role:view'],
      },
    },
    {
      path: 'config',
      name: 'systemConfig',
      component: () => import('@/views/system/config/index.vue'),
      meta: {
        locale: 'menu.system.config',
        requiresAuth: true,
        permissions: ['config:export', 'config:import'],
      },
    },
    {
      path: 'env',
      name: 'systemEnv',
      component: () => import('@/views/env/index.vue'),
      meta: {
        locale: 'menu.system.env',
        requiresAuth: true,
        permissions: ['env:view'],
      },
    },
    {
      path: 'notify',
      name: 'systemNotify',
      component: () => import('@/views/system/notify/index.vue'),
      meta: {
        locale: 'menu.system.notify',
        requiresAuth: true,
        permissions: ['notify:view'],
      },
    },
  ],
};

export default SYSTEM;
