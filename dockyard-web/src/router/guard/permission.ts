import type { Router } from 'vue-router';
import NProgress from 'nprogress';

import usePermission from '@/hooks/permission';
import { FORBIDDEN, NOT_FOUND, REDIRECT_ROUTE_NAME } from '../constants';

export default function setupPermissionGuard(router: Router) {
  router.beforeEach(async (to, from, next) => {
    const Permission = usePermission();
    const permissionsAllow = Permission.accessRouter(to);

    // 根路径已在 userLoginInfo 守卫中处理，这里直接放行
    if (to.path === '/' || to.path === '' || to.name === 'root') {
      next();
      NProgress.done();
      return;
    }

    // 放行 redirect 路由(用于重新加载页面)
    if (to.name === REDIRECT_ROUTE_NAME) {
      next();
      NProgress.done();
      return;
    }

    // 权限点校验：已登录但缺权限点走 403（明确告知无权限），未知路径仍走 404
    if (permissionsAllow) {
      next();
    } else if (to.matched.length) {
      next(FORBIDDEN);
    } else {
      next(NOT_FOUND);
    }

    NProgress.done();
  });
}
