export const NOT_FOUND = {
  name: 'notFound',
};

/** 已登录但权限点不匹配：走 403 而不是 404，避免把"无权限"伪装成"页面不存在" */
export const FORBIDDEN = {
  name: '403',
};

export const REDIRECT_ROUTE_NAME = 'Redirect';

const DEFAULT_ROUTE_NAME = 'workplace';

export const DEFAULT_ROUTE = {
  title: 'menu.dashboard.workplace',
  name: DEFAULT_ROUTE_NAME,
  fullPath: '/dashboard/workplace',
};
