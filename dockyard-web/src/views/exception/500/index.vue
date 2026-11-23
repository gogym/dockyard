<template>
  <div class="container">
    <Breadcrumb :items="['menu.exception', 'menu.exception.500']" />
    <div class="content">
      <ExceptionPage
        status="500"
        :title="$t('exception.result.500.title')"
        :description="$t('exception.result.500.description')"
        show-retry
      />
    </div>
  </div>
</template>

<script lang="ts" setup>
  import ExceptionPage from '../components/exception-page.vue';
</script>

<script lang="ts">
  export default {
    name: '500',
  };
</script>

<style scoped lang="less">
  .container {
    display: flex;
    flex-direction: column;
    height: 100%;
    padding: 0 20px 20px;

    .content {
      display: flex;
      flex: 1;
      min-height: 0;
    }
  }
</style>
