import { defineConfig } from 'vite';
import configDev from './config/vite.config.dev';
import configPreview from './config/vite.config.preview';
import configProd from './config/vite.config.prod';

/**
 * 根目录 vite.config.ts 入口
 * 根据 mode 自动选择开发/预览/生产配置
 * 确保 .env* 文件从项目根目录加载
 */
export default defineConfig(({ mode }) => {
  if (mode === 'development') {
    return configDev(mode);
  }
  if (mode === 'preview') {
    return configPreview(mode);
  }
  return configProd(mode);
});
