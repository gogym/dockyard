<template>
  <div class="empty-state" :class="`empty-state-${size}`">
    <svg class="empty-illustration" viewBox="0 0 160 120" fill="none" xmlns="http://www.w3.org/2000/svg">
      <rect
        x="30"
        y="22"
        width="100"
        height="72"
        rx="10"
        stroke="var(--color-border-3)"
        stroke-width="2"
        stroke-dasharray="6 6"
      />
      <rect x="48" y="42" width="64" height="6" rx="3" fill="var(--color-fill-3)" />
      <rect x="48" y="56" width="46" height="6" rx="3" fill="var(--color-fill-3)" />
      <rect x="48" y="70" width="56" height="6" rx="3" fill="var(--color-fill-3)" />
      <circle cx="120" cy="96" r="14" fill="var(--color-primary-light-1)" />
      <path
        d="M115 96h10M120 91v10"
        stroke="rgb(var(--primary-6))"
        stroke-width="2.4"
        stroke-linecap="round"
      />
    </svg>
    <div v-if="title" class="empty-title">{{ title }}</div>
    <div v-if="description" class="empty-desc">{{ description }}</div>
    <div v-if="$slots.default" class="empty-action">
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
  /**
   * 统一空状态：品牌化插画 + 标题 + 描述 + 操作按钮
   * 用于表格空态、图表无数据、列表为空等场景
   */
  withDefaults(
    defineProps<{
      title?: string;
      description?: string;
      size?: 'small' | 'default';
    }>(),
    { title: '', description: '', size: 'default' }
  );
</script>

<style scoped lang="less">
  .empty-state {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    padding: 32px 16px;
    text-align: center;
  }

  .empty-illustration {
    width: 148px;
    height: auto;
    margin-bottom: 12px;
  }

  .empty-title {
    font-size: 14px;
    font-weight: 500;
    color: var(--color-text-2);
  }

  .empty-desc {
    max-width: 380px;
    margin-top: 6px;
    font-size: 12px;
    line-height: 18px;
    color: var(--color-text-3);
  }

  .empty-action {
    margin-top: 16px;
  }

  .empty-state-small {
    padding: 16px 8px;

    .empty-illustration {
      width: 92px;
      margin-bottom: 8px;
    }

    .empty-title {
      font-size: 13px;
      font-weight: 400;
      color: var(--color-text-3);
    }
  }
</style>
