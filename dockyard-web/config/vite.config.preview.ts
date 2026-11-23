import configBuild from './vite.config.prod';

/**
 * 预览与生产用同一套构建产物，差别只在加载 .env.preview（接口地址指向预览环境）。
 * 之前两份配置逐行重复，改构建参数时很容易只改一边。
 */
export default configBuild;
