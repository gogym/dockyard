import type { RouteLocationNormalized } from 'vue-router';
import { defineStore } from 'pinia';
import { DEFAULT_ROUTE, REDIRECT_ROUTE_NAME } from '@/router/constants';
import { TabBarState, TagProps } from './types';

const formatTag = (route: RouteLocationNormalized): TagProps => {
  const { name, meta, fullPath, query } = route;
  return {
    title: meta.locale || '',
    name: String(name),
    fullPath,
    query,
  };
};

const BAN_LIST = [REDIRECT_ROUTE_NAME];

/**
 * 标签页只管列表：全局没有 <keep-alive>（router-view 直接渲染组件），
 * 原先跟随 tagList 维护的 cacheTabList/getCacheList 无人消费，"刷新当前页"
 * 本来就是靠 REDIRECT 路由重新挂载实现的。
 */
const useAppStore = defineStore('tabBar', {
  state: (): TabBarState => ({
    tagList: [DEFAULT_ROUTE],
  }),

  getters: {
    getTabList(): TagProps[] {
      return this.tagList;
    },
  },

  actions: {
    updateTabList(route: RouteLocationNormalized) {
      if (BAN_LIST.includes(route.name as string)) {
        return;
      }
      this.tagList.push(formatTag(route));
    },
    deleteTag(idx: number) {
      this.tagList.splice(idx, 1);
    },
    freshTabList(tags: TagProps[]) {
      this.tagList = tags;
    },
    resetTabList() {
      this.tagList = [DEFAULT_ROUTE];
    },
  },
});

export default useAppStore;
