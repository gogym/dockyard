<template>
  <div class="not-found">
    <ExceptionPage
      status="404"
      :title="$t('exception.result.404.title')"
      :description="$t('exception.result.404.description')"
    />
  </div>
</template>

<script lang="ts" setup>
  import ExceptionPage from '@/views/exception/components/exception-page.vue';
</script>

<style scoped lang="less">
  .not-found {
    display: flex;
    align-items: center;
    justify-content: center;
    min-height: 100vh;
    padding: 24px;
    background-color: var(--color-fill-2);

    :deep(.exception-page) {
      width: 100%;
      max-width: 720px;
      min-height: 420px;
    }
  }
</style>
