/**
 * 剪贴板写入： Clipboard API 只在安全上下文可用，且可能被权限策略拒绝，
 * 两种情况都回退到临时 textarea + execCommand；两条路径都失败才 reject，
 * 提示文案（成功/失败）由调用方按自身语境决定。
 */

/** 非安全上下文回退方案：临时 textarea 选中后执行 copy 命令 */
const copyBySelection = (text: string) => {
  const textarea = document.createElement('textarea');
  textarea.value = text;
  // 固定定位 + 透明，避免插入可见内容造成页面跳动
  textarea.style.position = 'fixed';
  textarea.style.opacity = '0';
  document.body.appendChild(textarea);
  textarea.select();
  document.execCommand('copy');
  document.body.removeChild(textarea);
};

export const copyToClipboard = async (text: string): Promise<void> => {
  if (navigator.clipboard && window.isSecureContext) {
    try {
      await navigator.clipboard.writeText(text);
      return;
    } catch {
      // 拒绝授权或非用户手势触发时降级，不直接报错
    }
  }
  copyBySelection(text);
};
