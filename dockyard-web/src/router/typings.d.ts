import 'vue-router';

declare module 'vue-router' {
  interface RouteMeta {
    permissions?: string[]; // 后端权限点（如 'server:view'），命中其一即可访问该页
    requiresAuth: boolean; // Whether login is required to access the current page (every route must declare)
    icon?: string; // The icon show in the side menu
    locale?: string; // The locale name show in side menu and breadcrumb
    hideInMenu?: boolean; // If true, it is not displayed in the side menu
    hideChildrenInMenu?: boolean; // if set true, the children are not displayed in the side menu
    activeMenu?: string; // if set name, the menu will be highlighted according to the name you set
    order?: number; // 菜单排序：值越小越靠前（use-menu-tree 与 findFirstMenu 都按升序排）
    noAffix?: boolean; // if set true, the tag will not affix in the tab-bar
  }
}
