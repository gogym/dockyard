import { ref } from 'vue';

/**
 * 待审批红点共享状态：站内通知中心（notification-center）轮询任务列表时一并维护，
 * 布局审批入口红点读取同一份数据，避免两个组件各自轮询同一接口。
 * 模块级单例：count 在通知中心每次刷新时更新，未挂载通知中心时保持 0
 */
const pendingApprovalCount = ref(0);

export function useApprovalBadge() {
  return { pendingApprovalCount };
}
