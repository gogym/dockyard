<template>
  <a-tag v-if="meta.text" :color="meta.color" :size="size" :title="title || meta.text">
    <icon-loading v-if="meta.spin" spin />
    {{ meta.text }}
  </a-tag>
</template>

<script setup lang="ts">
  /**
   * 统一状态标签：任务状态 / 触发方式 / 部署动作 / 容器状态 / 健康检查 / 启用状态
   * 集中管理颜色与文案，避免各页面重复散落判断逻辑
   */
  import { computed } from 'vue';
  import { useI18n } from 'vue-i18n';

  type StatusKind = 'task' | 'trigger' | 'action' | 'container' | 'health' | 'enabled' | 'service';

  interface StatusMeta {
    color: string;
    text: string;
    spin?: boolean;
  }

  const props = withDefaults(
    defineProps<{
      kind: StatusKind;
      value?: string | number | null;
      size?: 'small' | 'medium' | 'large';
      label?: string;
      labelOn?: string;
      labelOff?: string;
      title?: string;
    }>(),
    { value: '', size: 'small' }
  );

  const { t } = useI18n();

  const TASK_STATUS: Record<string, { color: string; key: string; spin?: boolean }> = {
    success: { color: 'green', key: 'deployList.statusSuccess' },
    failed: { color: 'red', key: 'deployList.statusFailed' },
    running: { color: 'blue', key: 'deployList.statusRunning', spin: true },
    canceled: { color: 'gray', key: 'deployList.statusCanceled' },
    awaiting_approval: { color: 'orange', key: 'deployList.statusAwaitingApproval' },
    pending: { color: 'orangered', key: 'deployList.statusPending' },
    // 触发器记录的跳过结果（非部署状态机，复用 triggerList 文案）
    skipped: { color: 'orange', key: 'triggerList.resultSkipped' },
  };

  const TRIGGER: Record<string, { color: string; key: string }> = {
    manual: { color: 'arcoblue', key: 'deployList.triggerManual' },
    webhook: { color: 'orangered', key: 'deployList.triggerWebhook' },
    cron: { color: 'purple', key: 'deployList.triggerCron' },
    rollback: { color: 'orange', key: 'deployList.triggerRollback' },
    auto_rollback: { color: 'red', key: 'deployList.triggerAutoRollback' },
    retry: { color: 'cyan', key: 'deployList.triggerRetry' },
  };

  const ACTION: Record<string, string> = {
    update: 'arcoblue',
    restart: 'orange',
    stop: 'red',
    start: 'gray',
  };

  const CONTAINER: Record<string, string> = {
    running: 'green',
    exited: 'gray',
    created: 'blue',
    paused: 'orange',
    restarting: 'orange',
    removing: 'red',
    dead: 'red',
  };

  const HEALTH: Record<string, string> = {
    healthy: 'green',
    unhealthy: 'red',
    starting: 'orange',
    none: 'gray',
  };

  const SERVICE: Record<string, { color: string; key: string }> = {
    backend: { color: 'green', key: 'serviceList.typeBackend' },
    frontend: { color: 'cyan', key: 'serviceList.typeFrontend' },
    infra: { color: 'gray', key: 'serviceList.typeInfra' },
  };

  const meta = computed<StatusMeta>(() => {
    const raw = props.value === undefined || props.value === null ? '' : String(props.value);
    switch (props.kind) {
      case 'task': {
        const def = TASK_STATUS[raw];
        if (!def) {return { color: 'gray', text: raw || '-' };}
        return { color: def.color, text: props.label || t(def.key), spin: def.spin };
      }
      case 'trigger': {
        const def = TRIGGER[raw] || TRIGGER.manual;
        return { color: def.color, text: props.label || t(def.key) };
      }
      case 'action':
        return { color: ACTION[raw] || 'gray', text: props.label || raw || '-' };
      case 'container':
        return { color: CONTAINER[raw] || 'gray', text: props.label || raw || '-' };
      case 'health':
        return { color: HEALTH[raw] || 'gray', text: props.label || raw || '-' };
      case 'enabled':
        return Number(raw) === 1
          ? { color: 'green', text: props.label || props.labelOn || t('credentialList.statusEnabled') }
          : { color: 'gray', text: props.label || props.labelOff || t('credentialList.statusDisabled') };
      case 'service': {
        const def = SERVICE[raw] || SERVICE.infra;
        return { color: def.color, text: props.label || t(def.key) };
      }
      default:
        return { color: 'gray', text: raw || '-' };
    }
  });
</script>
