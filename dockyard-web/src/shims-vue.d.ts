// .vue 单文件组件类型声明（供 .ts 中 typeof import('*.vue') 解析）
declare module '*.vue' {
  import type { DefineComponent } from 'vue';

  const component: DefineComponent<Record<string, never>, Record<string, never>, any>;
  export default component;
}

// 菜单组件在 vue 文件内使用 JSX 渲染 Arco 组件：放宽 JSX 元素类型检查
declare global {
  // 构建期注入的应用版本号（见 vite.config.base.ts define）
  const __APP_VERSION__: string;

  namespace JSX {
    interface IntrinsicElements {
      [elem: string]: any;
    }
  }
}

export {};
