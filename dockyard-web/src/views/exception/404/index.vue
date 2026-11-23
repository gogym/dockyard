<template>
  <div class="container">
    <Breadcrumb :items="['menu.exception', 'menu.exception.404']" />
    <div class="content">
      <ExceptionPage
        status="404"
        :title="$t('exception.result.404.title')"
        :description="$t('exception.result.404.description')"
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
    name: '404',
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
