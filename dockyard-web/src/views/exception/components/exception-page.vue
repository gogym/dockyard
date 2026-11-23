<template>
  <div class="exception-page">
    <div class="exception-visual" :class="`exception-visual-${status}`">
      <div class="exception-glow" />
      <div class="exception-code">{{ status }}</div>
    </div>
    <div class="exception-title">{{ title }}</div>
    <div class="exception-desc">{{ description }}</div>
    <div class="exception-actions">
      <a-button v-if="showRetry" @click="handleRetry">
        <template #icon><icon-refresh /></template>
        {{ t('common.retry') }}
      </a-button>
      <a-button type="primary" @click="handleBack">
        <template #icon><icon-home /></template>
        {{ t('common.backHome') }}
      </a-button>
    </div>
  </div>
</template>

<script setup lang="ts">
  /**
   * 异常页统一视图：品牌色错误码 + 说明 + 操作入口
   * 403 / 404 / 500 共用，避免三份重复模板
   */
  import { useRouter } from 'vue-router';
  import { useI18n } from 'vue-i18n';

  withDefaults(
    defineProps<{
      status: '403' | '404' | '500';
      title: string;
      description: string;
      showRetry?: boolean;
    }>(),
    { showRetry: false }
  );

  const { t } = useI18n();
  const router = useRouter();

  /** 重新加载当前地址（路由级刷新，不重建整个应用实例） */
  const handleRetry = () => {
    router.go(0);
  };

  const handleBack = () => {
    router.push('/');
  };
</script>

<style scoped lang="less">
  .exception-page {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    padding: 40px 24px;
    text-align: center;
    background-color: var(--color-bg-2);
    border-radius: 10px;
  }

  .exception-visual {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    max-width: 460px;
    height: 176px;

    // 点阵底纹，向四周淡出
    &::before {
      content: '';
      position: absolute;
      inset: 0;
      background-image: radial-gradient(var(--color-border-2) 1px, transparent 1px);
      background-size: 16px 16px;
      opacity: 0.55;
      -webkit-mask-image: radial-gradient(circle at center, #000 18%, transparent 72%);
      mask-image: radial-gradient(circle at center, #000 18%, transparent 72%);
    }
  }

  .exception-glow {
    position: absolute;
    width: 240px;
    height: 240px;
    background: radial-gradient(circle, var(--glow-color), transparent 68%);
    border-radius: 50%;
    opacity: 0.9;
  }

  .exception-code {
    position: relative;
    z-index: 1;
    padding-left: 8px;
    font-family: 'JetBrains Mono', Consolas, Menlo, monospace;
    font-size: 104px;
    font-weight: 800;
    line-height: 1;
    letter-spacing: 8px;
    background-image: linear-gradient(135deg, var(--code-from), var(--code-to));
    -webkit-background-clip: text;
    background-clip: text;
    -webkit-text-fill-color: transparent;
  }

  // 三种状态的主色（默认按 404 的主色处理）
  .exception-visual {
    --glow-color: rgb(var(--primary-1));
    --code-from: rgb(var(--primary-6));
    --code-to: rgb(var(--primary-3));
  }

  .exception-visual-403 {
    --glow-color: rgb(var(--orange-1));
    --code-from: rgb(var(--orange-6));
    --code-to: rgb(var(--orange-3));
  }

  .exception-visual-500 {
    --glow-color: rgb(var(--red-1));
    --code-from: rgb(var(--red-6));
    --code-to: rgb(var(--red-3));
  }

  .exception-title {
    margin-top: 4px;
    font-size: 20px;
    font-weight: 600;
    color: var(--color-text-1);
  }

  .exception-desc {
    max-width: 440px;
    margin-top: 8px;
    font-size: 13px;
    line-height: 22px;
    color: var(--color-text-3);
  }

  .exception-actions {
    display: flex;
    gap: 12px;
    margin-top: 24px;
  }

  @media (max-width: @screen-sm) {
    .exception-code {
      font-size: 76px;
    }

    .exception-visual {
      height: 128px;
    }

    .exception-actions {
      flex-direction: column;
      width: 100%;
      max-width: 240px;

      :deep(.arco-btn) {
        width: 100%;
      }
    }
  }
</style>
