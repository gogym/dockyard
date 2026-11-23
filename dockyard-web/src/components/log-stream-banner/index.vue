<template>
  <div class="log-stream-lost" role="alert">
    <icon-exclamation-circle class="log-stream-lost-icon" />
    <span>{{
      status === 'reconnecting'
        ? t('deployList.logStreamRetrying', { n: retryCount })
        : t('deployList.logStreamLost')
    }}</span>
    <a-button size="mini" type="outline" @click="emit('reconnect')">
      <template #icon><icon-refresh /></template>
      {{ t('deployList.logStreamReconnect') }}
    </a-button>
  </div>
</template>

<script setup lang="ts">
  /**
   * 日志流断线提示条：SSE 自动重连中 / 重试超限两种态共用，带手动重连入口。
   * 是否展示由调用方决定（部署任务日志与容器运行日志抽屉的可见条件不同）
   */
  import { useI18n } from 'vue-i18n';
  import type { LogStreamStatus } from '@/hooks/use-log-stream';

  defineProps<{
    status: LogStreamStatus;
    retryCount: number;
  }>();

  const emit = defineEmits<{ (e: 'reconnect'): void }>();

  const { t } = useI18n();
</script>

<style scoped lang="less">
  .log-stream-lost {
    display: flex;
    gap: 8px;
    align-items: center;
    justify-content: center;
    margin-bottom: 8px;
    padding: 6px;
    color: rgb(var(--orange-6));
    font-size: 12px;
    background-color: var(--color-fill-1);
    border: 1px solid rgb(var(--orange-6) 0.4);
    border-radius: 4px;

    .log-stream-lost-icon {
      flex-shrink: 0;
    }
  }
</style>
