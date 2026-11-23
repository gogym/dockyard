<template>
  <div class="tab-bar-container">
    <div class="tab-bar-scroll">
      <div class="tags-wrap">
        <tab-item
          v-for="(tag, index) in tagList"
          :key="tag.fullPath"
          :index="index"
          :item-data="tag"
        />
      </div>
    </div>
  </div>
</template>

<script lang="ts" setup>
  import { computed, onUnmounted } from 'vue';
  import type { RouteLocationNormalized } from 'vue-router';
  import {
    listenerRouteChange,
    removeRouteListener,
  } from '@/utils/route-listener';
  import { useTabBarStore } from '@/store';
  import tabItem from './tab-item.vue';

  const tabBarStore = useTabBarStore();

  const tagList = computed(() => {
    return tabBarStore.getTabList;
  });

  const handleRouteChange = (route: RouteLocationNormalized) => {
    if (
      !route.meta.noAffix &&
      !tagList.value.some((tag) => tag.fullPath === route.fullPath)
    ) {
      tabBarStore.updateTabList(route);
    }
  };
  listenerRouteChange(handleRouteChange, true);

  onUnmounted(() => {
    removeRouteListener(handleRouteChange);
  });
</script>

<style scoped lang="less">
  .tab-bar-container {
    flex-shrink: 0;
    height: 40px;
    padding: 0 20px;
    background-color: var(--color-bg-2);
    border-bottom: 1px solid var(--color-border-2);

    .tab-bar-scroll {
      height: 100%;
      overflow-x: auto;
      overflow-y: hidden;

      &::-webkit-scrollbar {
        height: 4px;
      }
      &::-webkit-scrollbar-thumb {
        background: var(--color-neutral-4);
        border-radius: 2px;
      }
      &::-webkit-scrollbar-track {
        background: transparent;
      }
    }

    .tags-wrap {
      display: inline-flex;
      align-items: center;
      height: 100%;
      white-space: nowrap;

      :deep(.arco-tag) {
        display: inline-flex;
        align-items: center;
        margin-right: 6px;
        cursor: pointer;
        &:first-child {
          .arco-tag-close-btn {
            display: none;
          }
        }
      }
    }
  }

  @media (max-width: @screen-lg) {
    .tab-bar-container {
      padding: 0 12px;
    }
  }
</style>
