import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

const DEPLOY: AppRouteRecordRaw = {
  path: '/deploy',
  name: 'deploy',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.deploy',
    requiresAuth: true,
    icon: 'icon-launch',
    order: 4,
  },
  children: [
    {
      path: 'list',
      name: 'deployList',
      component: () => import('@/views/deploy/list.vue'),
      meta: {
        locale: 'menu.deploy.list',
        requiresAuth: true,
        permissions: ['deploy:view'],
      },
    },
    {
      // 服务状态（原部署页弹窗独立成页）：容器运行状态与运行日志
      path: 'status',
      name: 'deployStatus',
      component: () => import('@/views/deploy/status.vue'),
      meta: {
        locale: 'menu.deploy.status',
        requiresAuth: true,
        permissions: ['deploy:view'],
      },
    },
    {
      path: 'approvals',
      name: 'deployApprovals',
      component: () => import('@/views/deploy/approvals.vue'),
      meta: {
        locale: 'menu.deploy.approvals',
        requiresAuth: true,
        permissions: ['deploy:view'],
      },
    },
    {
      path: 'report',
      name: 'deployReport',
      component: () => import('@/views/deploy/report.vue'),
      meta: {
        locale: 'menu.deploy.report',
        requiresAuth: true,
        permissions: ['deploy:view'],
      },
    },
    {
      // 编排组（原独立一级菜单收敛至此）
      path: 'group',
      name: 'groupList',
      component: () => import('@/views/group/index.vue'),
      meta: {
        locale: 'menu.deploy.group',
        requiresAuth: true,
        permissions: ['group:view'],
      },
    },
    {
      // 触发器监控（原独立一级菜单收敛至此）
      path: 'trigger',
      name: 'triggerList',
      component: () => import('@/views/trigger/list.vue'),
      meta: {
        locale: 'menu.deploy.trigger',
        requiresAuth: true,
        permissions: ['trigger:view'],
      },
    },
    // 旧路径兼容重定向（收藏链接），不进菜单
    {
      path: '/group/:pathMatch(.*)*',
      name: 'groupRedirect',
      redirect: '/deploy/group',
      meta: { requiresAuth: true, hideInMenu: true },
    },
    {
      path: '/trigger/:pathMatch(.*)*',
      name: 'triggerRedirect',
      redirect: '/deploy/trigger',
      meta: { requiresAuth: true, hideInMenu: true },
    },
  ],
};

export default DEPLOY;
