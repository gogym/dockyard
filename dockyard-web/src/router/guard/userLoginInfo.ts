import type { Router, LocationQueryRaw } from 'vue-router';
import NProgress from 'nprogress'; // progress bar

import { useUserStore } from '@/store';
import { isLogin } from '@/utils/auth';
import usePermission from '@/hooks/permission';
import appClientMenus from '@/router/app-menus';
import { FORBIDDEN } from '../constants';
import { findFirstMenu } from '../first-menu';

/**
 * 登录后回跳地址的中转存储键。
 * 登录表单成功后固定 push('/')（不读 redirect query），仅靠 URL 参数无法把原路径带回，
 * 故守卫在未登录拦截时写入 sessionStorage，由 '/' 分支消费
 */
const LOGIN_REDIRECT_KEY = 'dy-login-redirect';

/** 读取并清除待回跳地址；登录页自身或非法值一律忽略 */
function consumeLoginRedirect(): string | null {
  try {
    const saved = sessionStorage.getItem(LOGIN_REDIRECT_KEY);
    sessionStorage.removeItem(LOGIN_REDIRECT_KEY);
    if (
      !saved ||
      !saved.startsWith('/') ||
      saved.startsWith('//') ||
      saved.startsWith('/login')
    ) {
      return null;
    }
    return saved;
  } catch {
    return null;
  }
}

export default function setupUserLoginInfoGuard(router: Router) {
  router.beforeEach(async (to, from, next) => {
    NProgress.start();
    const userStore = useUserStore();

    // 根路径 '/' 由本守卫统一处理登录和跳转
    if (to.path === '/' || to.path === '' || to.name === 'root') {
      if (!isLogin()) {
        // 未登录：跳转到登录页
        next({ name: 'login', replace: true });
        NProgress.done();
        return;
      }

      // 已登录但还没拉到用户信息（infoLoaded 而非 roles 长度：无角色账号 roles 恒为空）
      if (!userStore.infoLoaded) {
        try {
          await userStore.info();
        } catch (error) {
          // 获取用户信息失败，登出并跳转到登录页
          // logout 内部调用 /auth/logout 可能因登录态失效而抛错，
          // 必须兜底，否则 next() 不会执行，页面会卡住不跳转
          try {
            await userStore.logout();
          } catch (e) {
            // 登出接口失败不影响跳转，本地登录态已在拦截器中清理
          }
          next({ name: 'login', replace: true });
          NProgress.done();
          return;
        }
      }

      // 登录前被拦截的原路径：优先回跳该页，而不是永远落在第一个菜单。
      // 用字符串 location 传递（stored 是 fullPath），{ path } 形式不会解析其中的查询串
      const savedRedirect = consumeLoginRedirect();
      if (savedRedirect) {
        next(savedRedirect);
        NProgress.done();
        return;
      }

      // 查找第一个可访问菜单并跳转（静态路由按 meta.order 排序，且过滤无权限页面）
      const Permission = usePermission();
      const firstMenu = findFirstMenu(appClientMenus, (route) =>
        Permission.accessRouter(route)
      );
      if (firstMenu) {
        next({ name: firstMenu.name as string, replace: true });
        NProgress.done();
        return;
      }

      // 没有任何可访问页面：登录后即无权限，比 404 更贴合事实
      next({ ...FORBIDDEN, replace: true });
      NProgress.done();
      return;
    }

    // 非根路径的登录验证
    if (isLogin()) {
      // 已登录但还没拉到用户信息：补拉一次，避免每次导航都打 /auth/info
      if (!userStore.infoLoaded) {
        try {
          await userStore.info();
        } catch (error) {
          // 获取用户信息失败，登出并跳转到登录页
          // 同上：logout 抛错时必须兜底，保证 next() 执行
          try {
            await userStore.logout();
          } catch (e) {
            // 登出接口失败不影响跳转，本地登录态已在拦截器中清理
          }
          next({ name: 'login', replace: true });
          NProgress.done();
          return;
        }
      }
      // 用户信息已加载，直接放行
      next();
    } else {
      if (to.name === 'login') {
        // 401 整页跳转带来的 /login?redirect=<原路径>：登录表单成功后固定 push('/')，
        // URL 参数会在跳转中丢失，这里镜像进 sessionStorage 供根路径分支消费
        const redirect = to.query.redirect;
        if (
          typeof redirect === 'string' &&
          redirect.startsWith('/') &&
          !redirect.startsWith('//')
        ) {
          try {
            sessionStorage.setItem(LOGIN_REDIRECT_KEY, redirect);
          } catch {
            // 隐私模式等存储异常时放弃回跳，不影响登录
          }
        }
        next();
        return;
      }
      // 未登录访问业务页：记录原路径（URL 参数供展示，sessionStorage 供登录后的 '/' 分支消费），
      // 再跳登录页；redirect 用 fullPath 而非路由名，登录后才能带回查询条件回跳
      try {
        sessionStorage.setItem(LOGIN_REDIRECT_KEY, to.fullPath);
      } catch {
        // 存储异常时仅退化为不回跳
      }
      next({
        name: 'login',
        query: {
          ...to.query,
          redirect: to.fullPath,
        } as LocationQueryRaw,
      });
    }
  });
}
