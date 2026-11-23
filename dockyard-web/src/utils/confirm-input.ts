/**
 * 危险操作输入确认：动态挂载确认弹窗，返回 Promise<boolean>。
 *
 * 用于替换高危操作（删除服务/凭据/服务器、生产部署等）的简单 popconfirm：
 * 用户需输入指定文本（如资源名称）后才能点击确认，避免误触。
 *
 * 用法：
 *   const ok = await confirmByInput({
 *     title: t('serviceList.deleteConfirmTitle'),
 *     content: t('serviceList.deleteConfirm'),
 *     keyword: record.name,
 *   });
 *   if (ok) await onDelete(record);
 */
import { createApp, h } from 'vue';
import ArcoVue from '@arco-design/web-vue';
import ArcoVueIcon from '@arco-design/web-vue/es/icon';
import ConfirmInputModal from '@/components/confirm-input/index.vue';

interface ConfirmInputOptions {
  title: string;
  /** 弹窗内的说明文字 */
  content?: string;
  /** 需要输入的确认文本；为空时无需输入即可确认 */
  keyword?: string;
  placeholder?: string;
  okText?: string;
  cancelText?: string;
}

export function confirmByInput(options: ConfirmInputOptions): Promise<boolean> {
  return new Promise((resolve) => {
    const container = document.createElement('div');
    document.body.appendChild(container);
    let settled = false;
    let cleanup: (() => void) | null = null;

    // 延迟卸载，给关闭动画留出时间
    const finish = (result: boolean) => {
      if (settled) {
        return;
      }
      settled = true;
      resolve(result);
      setTimeout(() => cleanup?.(), 300);
    };

    const app = createApp({
      render: () =>
        h(ConfirmInputModal, {
          ...options,
          onConfirm: () => finish(true),
          onCancel: () => finish(false),
        }),
    });
    app.use(ArcoVue as never).use(ArcoVueIcon as never);
    app.mount(container);
    cleanup = () => {
      app.unmount();
      container.remove();
    };
  });
}
