import { resolve } from 'path';
import vue from '@vitejs/plugin-vue';
import vueJsx from '@vitejs/plugin-vue-jsx';
import svgLoader from 'vite-svg-loader';
import type { UserConfig } from 'vite';
import pkg from '../package.json';
import configArcoStyleImportPlugin from './plugin/arcoStyleImport';

/**
 * 三种 mode 共用的基础配置。
 * 做成函数而不是常量：define 里的字面量要在配置求值时就确定，
 * 依赖 process.env.NODE_ENV 的隐式注入不可靠（vite build 之外没人设置它）。
 */
export default function configBase(mode: string): UserConfig {
  const isProd = mode !== 'development';
  return {
    plugins: [
      vue(),
      vueJsx(),
      svgLoader({ svgoConfig: {} }),
      // arco 组件样式按需注入；组件本身在 main.ts 全量注册，两者不冲突
      configArcoStyleImportPlugin(),
    ],
    resolve: {
      alias: [
        {
          find: '@',
          replacement: resolve(__dirname, '../src'),
        },
        {
          find: 'assets',
          replacement: resolve(__dirname, '../src/assets'),
        },
        {
          find: 'vue',
          // 运行时构建：唯一的动态图标模板已改走 resolveComponent，不再需要模板编译器
          replacement: 'vue/dist/vue.runtime.esm-bundler.js',
        },
        {
          find: 'vue-i18n',
          // esm-bundler 版可被 tree-shake；cjs 版整包进产物且会关掉库内的生产分支
          replacement: 'vue-i18n/dist/vue-i18n.esm-bundler.js',
        },
      ],
      extensions: ['.ts', '.js'],
    },
    define: {
      // vite:define 自带 process.env. → ({}).（防止浏览器里 ReferenceError），
      // 这条只补上没有尾点的裸 process.env 引用
      'process.env': {},
      // vite 默认用 process.env.NODE_ENV || mode，--mode preview 时会写成 "preview"，
      // 库内的 !== 'production' 分支就打不进生产包；这里按 mode 强制归一
      'process.env.NODE_ENV': JSON.stringify(
        isProd ? 'production' : 'development'
      ),
      '__VUE_OPTIONS_API__': JSON.stringify(true),
      '__VUE_PROD_DEVTOOLS__': JSON.stringify(false),
      // vue-i18n 9 composer 模式：legacy API 与 intlify devtools 全部裁掉
      '__VUE_I18N_FULL_INSTALL__': JSON.stringify(true),
      '__VUE_I18N_LEGACY_API__': JSON.stringify(false),
      '__INTLIFY_PROD_DEVTOOLS__': JSON.stringify(false),
      '__APP_VERSION__': JSON.stringify(pkg.version),
    },
    css: {
      preprocessorOptions: {
        less: {
          modifyVars: {
            hack: `true; @import (reference) "${resolve(
              'src/assets/style/breakpoint.less'
            )}";`,
          },
          javascriptEnabled: true,
        },
      },
    },
  };
}
