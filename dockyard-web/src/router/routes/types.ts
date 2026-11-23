import { defineComponent } from 'vue';
import type {
  RouteMeta,
  NavigationGuard,
  RouteRecordRedirectOption,
} from 'vue-router';

type Component<T = any> =
  | ReturnType<typeof defineComponent>
  | (() => Promise<{ default: ReturnType<typeof defineComponent> }>)
  | (() => Promise<T>);

export interface AppRouteRecordRaw {
  path: string;
  name?: string | symbol;
  meta?: RouteMeta;
  // redirect/component 可选：app-menus 映射出的菜单对象会剥掉这些字段
  redirect?: RouteRecordRedirectOption | string;
  // component 可选：app-menus 映射出的菜单对象会剥掉该字段
  component?: Component | string;
  children?: AppRouteRecordRaw[];
  alias?: string | string[];
  props?: Record<string, any> | boolean;
  beforeEnter?: NavigationGuard | NavigationGuard[];
  fullPath?: string;
}
