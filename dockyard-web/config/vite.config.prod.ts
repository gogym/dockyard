import { mergeConfig } from 'vite';
import type { UserConfig } from 'vite';
import configBase from './vite.config.base';
import configCompressPlugin from './plugin/compress';
import configVisualizerPlugin from './plugin/visualizer';

/**
 * 构建期配置（prod 与 preview 共用）。
 * arco 组件在 main.ts 全量注册，所以这里不挂 unplugin-vue-components 的 ArcoResolver：
 * 组件已由全局注册表解析，解析器只会让 dev 与构建期的组件来源不一致。
 */
const buildOverrides: UserConfig = {
  plugins: [configCompressPlugin('gzip'), configVisualizerPlugin()],
  build: {
    rollupOptions: {
      output: {
        manualChunks: {
          arco: ['@arco-design/web-vue'],
          chart: ['echarts', 'vue-echarts'],
          vue: ['vue', 'vue-router', 'pinia', '@vueuse/core', 'vue-i18n'],
        },
      },
    },
    // 原来写在 rollupOptions 里：rollup 只认 build.chunkSizeWarningLimit，
    // 每次构建都吐 "Unknown input options" 并忽略该阈值
    chunkSizeWarningLimit: 2000,
  },
};

export default (mode: string) => mergeConfig(buildOverrides, configBase(mode));
