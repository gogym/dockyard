import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

const SERVICE: AppRouteRecordRaw = {
  path: '/service',
  name: 'service',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.service',
    requiresAuth: true,
    icon: 'icon-apps',
    order: 2,
  },
  children: [
    {
      path: 'list',
      name: 'serviceList',
      component: () => import('@/views/service/list.vue'),
      meta: {
        locale: 'menu.service.list',
        requiresAuth: true,
        permissions: ['service:view'],
      },
    },
  ],
};

export default SERVICE;
