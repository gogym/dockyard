import type { Directive, DirectiveBinding } from 'vue';
import usePermission from '@/hooks/permission';

/**
 * 元素级权限指令 v-permission：按后端权限点控制显隐，语义与控制器上的 @RequiresPermission 一致。
 *
 * 命中所需权限点之一即可见（超级管理员的 '*' 放行一切），否则从 DOM 移除元素。
 * 后端返回的 roles 只是角色编码，不参与授权判定，所以这里判定的是 userStore.permissions。
 *
 * 用法：
 *   <a-button v-permission="['deploy:approve']">审批通过</a-button>
 *   <a-button v-permission="['server:edit', 'server:delete']">保存</a-button>
 */

/** 是否拥有访问权限：命中 '*' 权限或 required 中任一权限点 */
function hasPermission(requiredPoints: string[]): boolean {
  return usePermission().has(requiredPoints);
}

function apply(el: HTMLElement, binding: DirectiveBinding<string[]>) {
  const required = binding.value || [];
  // 未指定所需权限点视为不限制，避免误伤
  if (!required.length) {
    return;
  }
  if (!hasPermission(required)) {
    el.parentNode?.removeChild(el);
  }
}

const permission: Directive = {
  mounted: apply,
  updated(el: HTMLElement, binding: DirectiveBinding<string[]>) {
    // 权限一般在登录后固定且不回填元素；仅在依赖变化时重新求值
    if (binding.value !== binding.oldValue) {
      apply(el, binding);
    }
  },
};

export default permission;
