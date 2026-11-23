import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';

/**
 * Vitest 独立配置：不与项目 vite.config 合并，避免 vite3/插件版本耦合。
 * 测试对象为纯逻辑（utils/hooks/composables/拦截器），不加载 .vue 组件。
 */
export default defineConfig({
  resolve: {
    alias: [
      {
        find: '@',
        replacement: fileURLToPath(new URL('./src', import.meta.url)),
      },
      {
        // 与 config/vite.config.base.ts 保持一致：拦截器等用例走的是同一份 vue-i18n 构建，
        // 否则测试验的是 cjs 版、线上跑的是 esm-bundler 版，i18n 相关回归测不出来
        find: 'vue-i18n',
        replacement: 'vue-i18n/dist/vue-i18n.esm-bundler.js',
      },
    ],
  },
  define: {
    __VUE_I18N_FULL_INSTALL__: JSON.stringify(true),
    __VUE_I18N_LEGACY_API__: JSON.stringify(false),
    __INTLIFY_PROD_DEVTOOLS__: JSON.stringify(false),
    __VUE_OPTIONS_API__: JSON.stringify(true),
    __VUE_PROD_DEVTOOLS__: JSON.stringify(false),
  },
  test: {
    // node 环境：用例只测纯逻辑，没有 DOM 需求；jsdom 会把 window/Blob/atob 注入
    // globalThis，使 Vite 的 transform 走浏览器分支（原因见 src/utils/testing/web-globals.ts）
    environment: 'node',
    // 被测链路里 @/locale 在模块作用域读 localStorage，桩必须在用例导入前就位
    setupFiles: ['src/utils/testing/web-globals.ts'],
    include: ['src/**/*.spec.ts'],
    globals: true,
    // 拦截器等用例需完整控制 window/localStorage，在文件内用 vi.stubGlobal 再打一层
  },
});
