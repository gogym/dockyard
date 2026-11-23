import { DEFAULT_LAYOUT } from '../base';
import { AppRouteRecordRaw } from '../types';

/**
 * 源码管理（只读源码洞察）：分支/标签浏览、提交历史、提交详情与 diff 对比，
 * 仓库来源为服务流水线 git_checkout 步骤配置，无任何写操作
 */
const REPO: AppRouteRecordRaw = {
  path: '/repo',
  name: 'repo',
  component: DEFAULT_LAYOUT,
  meta: {
    locale: 'menu.repo',
    requiresAuth: true,
    icon: 'icon-code',
    order: 5,
  },
  children: [
    {
      path: 'index',
      name: 'repoIndex',
      component: () => import('@/views/repo/index.vue'),
      meta: {
        locale: 'menu.repo.index',
        requiresAuth: true,
        permissions: ['repo:view'],
      },
    },
  ],
};

export default REPO;
