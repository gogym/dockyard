import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

const AUDIT: AppRouteRecordRaw = {
  path: '/audit',
  name: 'audit',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.audit',
    requiresAuth: true,
    icon: 'icon-file',
    order: 6,
  },
  children: [
    {
      path: 'list',
      name: 'auditList',
      component: () => import('@/views/audit/list.vue'),
      meta: {
        locale: 'menu.audit.list',
        requiresAuth: true,
        permissions: ['audit:view'],
      },
    },
  ],
};

export default AUDIT;
