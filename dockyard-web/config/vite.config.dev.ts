import { mergeConfig } from 'vite';
import eslint from 'vite-plugin-eslint';
import configBase from './vite.config.base';

export default (mode: string) =>
  mergeConfig(
    {
      plugins: [
        eslint({
          cache: false,
          include: ['src/**/*.ts', 'src/**/*.tsx', 'src/**/*.vue'],
          exclude: ['node_modules'],
        }),
      ],
      server: {
        open: true,
        fs: {
          strict: true,
        },
        // Proxy /api to the backend to avoid CORS in development
        proxy: {
          '/api': {
            target: 'http://120.196.88.157:6703',
            changeOrigin: true,
          },
        },
      },
    },
    configBase(mode)
  );
