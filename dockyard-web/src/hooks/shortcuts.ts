/**
 * 全局快捷键注册表：统一管理 window keydown 监听与组合键匹配。
 *
 * 设计要点：
 * - 输入框 / 文本域 / 可编辑元素聚焦时默认不触发（ignoreInInput 可覆盖），避免打字误触
 * - ctrl 表示 Ctrl（Windows/Linux）或 Cmd（macOS），与命令面板 Ctrl/Cmd + K 语义一致
 * - 首个匹配的快捷键执行后短路，避免同键多注册冲突
 *
 * 用法：
 *   useGlobalShortcuts([
 *     { key: 'd', ctrl: true, shift: true, handler: () => router.push(...) },
 *     { key: '1', alt: true, handler: () => switchToTab(1) },
 *   ]);
 */
import { onMounted, onUnmounted } from 'vue';

interface ShortcutDef {
  /** 主键（不区分大小写），如 'k'、'd'、'1' */
  key: string;
  /** Ctrl 或 Cmd */
  ctrl?: boolean;
  alt?: boolean;
  shift?: boolean;
  handler: (e: KeyboardEvent) => void;
  /** 是否在输入框聚焦时忽略（默认 true） */
  ignoreInInput?: boolean;
}

const isEditableTarget = (e: KeyboardEvent): boolean => {
  const el = e.target as HTMLElement | null;
  if (!el) {
    return false;
  }
  const tag = el.tagName;
  return (
    tag === 'INPUT' ||
    tag === 'TEXTAREA' ||
    tag === 'SELECT' ||
    el.isContentEditable
  );
};

export default function useGlobalShortcuts(defs: ShortcutDef[]) {
  const onKeydown = (e: KeyboardEvent) => {
    for (const def of defs) {
      if (e.key.toLowerCase() !== def.key.toLowerCase()) {
        continue;
      }
      if ((def.ctrl ?? false) !== (e.ctrlKey || e.metaKey)) {
        continue;
      }
      if ((def.alt ?? false) !== e.altKey) {
        continue;
      }
      if ((def.shift ?? false) !== e.shiftKey) {
        continue;
      }
      if ((def.ignoreInInput ?? true) && isEditableTarget(e)) {
        continue;
      }
      e.preventDefault();
      def.handler(e);
      return;
    }
  };

  onMounted(() => window.addEventListener('keydown', onKeydown));
  onUnmounted(() => window.removeEventListener('keydown', onKeydown));
}
