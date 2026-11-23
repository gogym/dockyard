import { createRouter, createWebHistory, RouteRecordRaw } from 'vue-router';
import NProgress from 'nprogress'; // progress bar
import 'nprogress/nprogress.css';

import { appRoutes } from './routes';
import { REDIRECT_MAIN, NOT_FOUND_ROUTE } from './routes/base';
import createRouteGuard from './guard';

NProgress.configure({ showSpinner: false }); // NProgress Configuration

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      name: 'root',
      // 不能写 redirect：路由记录上的 redirect 在导航守卫之前就被解析掉了，
      // '/' 分支（登录态判断 + 登录后回跳 + 落到第一个可访问菜单）将永远不生效。
      // 空组件只为满足路由表类型要求——守卫对 '/' 必定 next(其他地址) 后返回，不会渲染到这里
      component: { render: () => null },
      meta: {
        requiresAuth: false,
      },
    },
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/login/index.vue'),
      meta: {
        requiresAuth: false,
      },
    },
    // 本地静态业务路由（菜单写死在前端）
    ...(appRoutes as unknown as RouteRecordRaw[]),
    REDIRECT_MAIN,
    NOT_FOUND_ROUTE,
  ],
  scrollBehavior() {
    return { top: 0 };
  },
});

createRouteGuard(router);

// 进度条兜底收尾：守卫里各分支各自 NProgress.done()，但只要导航被中止（next(false)）、
// 组件加载失败或守卫抛错，进度条就永远停在页顶。这里统一收尾，done 可重复调用。
router.afterEach(() => {
  NProgress.done();
});
router.onError(() => {
  NProgress.done();
});

export default router;
