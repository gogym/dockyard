import { h, resolveComponent, type VNode } from 'vue';

/**
 * 把图标名（meta.icon / 命令面板里写的 'icon-user' 这类字符串）渲染成
 * app.use(ArcoVueIcon) 注册的全局组件。
 *
 * 不用 compile('<icon-user/>')：动态模板编译要求打包带上 Vue 运行时模板编译器
 * （vue.esm-bundler，约 30KB gzip），而全局注册表本身就能按名字解析到组件。
 *
 * 返回的函数由 arco 的 icon 插槽/`:is` 在渲染期调用——resolveComponent 依赖
 * 当前渲染实例，脱离渲染上下文调用会解析不到组件，所以这里只返回函数不返回节点。
 */
const cache = new Map<string, () => VNode>();

export function renderIcon(name?: string): (() => VNode) | null {
  if (!name) {
    return null;
  }
  let node = cache.get(name);
  if (!node) {
    node = () => h(resolveComponent(name));
    cache.set(name, node);
  }
  return node;
}
