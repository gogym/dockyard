<template>
  <a-layout class="payment-layout">
    <!-- 左侧路由菜单栏（全高） -->
    <a-layout-sider
      v-if="!isMobile"
      class="layout-sider"
      :collapsed="collapsed"
      :collapsible="false"
      :width="collapsed ? 80 : 260"
      :theme="'light'"
      trigger="none"
    >
      <!-- Logo 区域 -->
      <div class="sider-header">
        <router-link :to="{ path: '/' }" class="logo-link">
          <img alt="logo" :src="logoSrc" class="logo-img" />
          <span v-if="!collapsed" class="logo-text">{{ appName }}</span>
        </router-link>
      </div>

      <!-- 菜单区域 -->
      <div class="sider-menu">
        <Menu />
      </div>

      <!-- 底部版本信息 -->
      <div class="sider-footer">
        <div class="version-info">
          <span class="version-label">Version</span>
          <span class="version-value">{{ appVersion }}</span>
        </div>
      </div>
    </a-layout-sider>

    <!-- 小屏抽屉菜单 -->
    <a-drawer
      v-if="isMobile"
      :visible="drawerVisible"
      placement="left"
      :footer="false"
      mask-closable
      :closable="false"
      :width="260"
      @cancel="drawerCancel"
    >
      <div class="sider-header" style="height: auto; padding: 20px">
        <img alt="logo" :src="logoSrc" class="logo-img" />
        <span class="logo-text">{{ appName }}</span>
      </div>
      <Menu />
    </a-drawer>

    <!-- 右侧内容区 -->
    <a-layout
      class="layout-right"
      :style="{ marginLeft: isMobile ? '0' : collapsed ? '80px' : '260px' }"
    >
      <!-- 顶部固定操作栏 -->
      <div class="layout-header">
        <div class="header-left">
          <!-- 折叠/展开按钮 -->
          <span class="header-icon" @click="toggleCollapse">
            <icon-menu-unfold v-if="collapsed" />
            <icon-menu-fold v-else />
          </span>
          <!-- 刷新按钮 -->
          <span class="header-icon" @click="handleRefresh">
            <icon-refresh :class="{ 'icon-rotate': isRefreshing }" />
          </span>
          <!-- 回到首页 -->
          <span class="header-icon header-icon-border" @click="goHome">
            <icon-home />
          </span>
          <!-- 面包屑 -->
          <a-breadcrumb class="header-breadcrumb">
            <a-breadcrumb-item v-for="item in breadcrumbs" :key="item.path">
              {{ item.title }}
            </a-breadcrumb-item>
          </a-breadcrumb>
        </div>
        <div class="header-right">
          <!-- 命令面板（Ctrl/⌘ K） -->
          <CommandPalette />
          <!-- 审批中心入口（有待审批任务时红点提示） -->
          <a-tooltip :content="t('layout.approvalEntry')">
            <span
              v-permission="['deploy:view']"
              class="header-icon approval-toggle"
              @click="goApprovals"
            >
              <a-badge
                :count="pendingApprovalCount"
                :max-count="99"
                :offset="[0, -2]"
              >
                <icon-safe />
              </a-badge>
            </span>
          </a-tooltip>
          <!-- 通知中心 -->
          <NotificationCenter />
          <!-- 语言切换 -->
          <a-dropdown trigger="click" @select="handleLocaleChange">
            <span
              class="header-icon locale-toggle"
              :title="t('layout.language')"
            >
              <icon-language />
            </span>
            <template #content>
              <a-doption
                v-for="opt in LOCALE_OPTIONS"
                :key="opt.value"
                :value="opt.value"
              >
                <div
                  class="locale-option"
                  :class="{
                    'locale-option-active': currentLocale === opt.value,
                  }"
                >
                  <span>{{ opt.label }}</span>
                  <icon-check v-if="currentLocale === opt.value" />
                </div>
              </a-doption>
            </template>
          </a-dropdown>
          <!-- 主题切换 -->
          <a-tooltip
            :content="isDark ? t('layout.themeLight') : t('layout.themeDark')"
          >
            <span class="header-icon theme-toggle" @click="toggleTheme">
              <icon-sun-fill v-if="isDark" />
              <icon-moon-fill v-else />
            </span>
          </a-tooltip>
          <!-- 用户信息下拉 -->
          <a-dropdown trigger="click">
            <div class="user-info">
              <a-avatar :size="30" :style="{ backgroundColor: avatarColor }">
                {{ avatarText }}
              </a-avatar>
              <span class="user-name">{{ userName }}</span>
              <icon-down />
            </div>
            <template #content>
              <a-doption @click="goUserInfo">
                <template #icon><icon-settings /></template>
                <span>{{ t('layout.userInfo') }}</span>
              </a-doption>
              <a-doption @click="goApiToken">
                <template #icon><icon-lock /></template>
                <span>{{ t('layout.apiToken') }}</span>
              </a-doption>
              <a-doption @click="handleLogout">
                <template #icon><icon-export /></template>
                <span>{{ t('layout.logout') }}</span>
              </a-doption>
            </template>
          </a-dropdown>
        </div>
      </div>

      <!-- 多标签页 -->
      <TabBar v-if="appStore.tabBar" />

      <!-- 页面主体内容 -->
      <a-layout-content class="layout-content">
        <router-view v-if="isRouterAlive" />
      </a-layout-content>
    </a-layout>

    <!-- 个人信息抽屉：资料、改昵称、改密码；退出登录由本布局确认 -->
    <UserProfileDrawer ref="profileDrawerRef" @logout="handleLogout" />
  </a-layout>
</template>

<script lang="ts" setup>
  import {
    ref,
    computed,
    provide,
    onMounted,
    nextTick,
    onUnmounted,
    watch,
  } from 'vue';
  import { useRouter, useRoute } from 'vue-router';
  import { useI18n } from 'vue-i18n';
  import { Modal } from '@arco-design/web-vue';
  import { useAppStore, useUserStore, useTabBarStore } from '@/store';
  import Menu from '@/components/menu/index.vue';
  import TabBar from '@/components/tab-bar/index.vue';
  import NotificationCenter from '@/components/notification-center/index.vue';
  import CommandPalette from '@/components/command-palette/index.vue';
  import useResponsive from '@/hooks/responsive';
  import useThemes from '@/hooks/themes';
  import useLocale from '@/hooks/locale';
  import useUser from '@/hooks/user';
  import { LOCALE_OPTIONS } from '@/locale';
  import { hashColor } from '@/utils';
  import useGlobalShortcuts from '@/hooks/shortcuts';
  import { useApprovalBadge } from '@/hooks/approval-badge';
  import logoSrc from '@/assets/logo.svg?url';
  import UserProfileDrawer from './components/user-profile-drawer.vue';

  const appStore = useAppStore();
  const userStore = useUserStore();
  const router = useRouter();
  const route = useRoute();
  const { t } = useI18n();
  const { logout } = useUser();
  const { isDark } = useThemes();
  const { currentLocale, changeLocale } = useLocale();
  useResponsive(true);

  /** 切换语言（useLocale 内部已做持久化与提示） */
  const handleLocaleChange = (value: unknown) => {
    const locale = String(value || '');
    if (!locale) {
      return;
    }
    changeLocale(locale);
  };

  // 恢复上次主题选择（与登录页 useDark 共用 arco-theme 存储）
  const savedDark = localStorage.getItem('arco-theme') === 'dark';
  if (savedDark !== isDark.value) {
    appStore.toggleTheme(savedDark);
  }

  /** 切换明暗主题并持久化 */
  const toggleTheme = () => {
    const next = !isDark.value;
    appStore.toggleTheme(next);
    localStorage.setItem('arco-theme', next ? 'dark' : 'light');
  };

  const appName = import.meta.env.VITE_APP_NAME || 'DockYard 部署管理平台';
  const appVersion = __APP_VERSION__;

  // 浏览器标题跟随当前路由与语言
  const pageTitle = computed(() => {
    const localeKey = route.meta?.locale as string | undefined;
    if (!localeKey) {
      return '';
    }
    const label = t(localeKey);
    return label === localeKey ? '' : label;
  });
  watch(
    pageTitle,
    (title) => {
      document.title = title ? `${title} - ${appName}` : appName;
    },
    { immediate: true }
  );

  // 同步 html lang，便于浏览器与读屏器识别当前语言
  watch(
    currentLocale,
    (locale) => {
      document.documentElement.lang = locale === 'zh-CN' ? 'zh-CN' : 'en';
    },
    { immediate: true }
  );
  const isInit = ref(false);
  const isRouterAlive = ref(true);
  const isRefreshing = ref(false);
  const drawerVisible = ref(false);
  const isMobile = ref(false);

  const collapsed = computed(() => appStore.menuCollapse);
  const userName = computed(
    () => userStore.name || userStore.account || t('layout.defaultUser')
  );
  const avatarText = computed(() =>
    (userName.value || '?').charAt(0).toUpperCase()
  );

  // 头像背景色
  const avatarColor = computed(() => hashColor(userStore.account || 'default'));

  // 面包屑：路由 meta 只声明 locale（i18n key），需按当前语言解析标题
  const breadcrumbs = computed(() => {
    const matched = route.matched;
    const items: { path: string; title: string }[] = [];
    for (const item of matched) {
      const localeKey = item.meta?.locale as string | undefined;
      const rawTitle = item.meta?.title as string | undefined;
      const key = localeKey || rawTitle;
      if (!key) {
        continue;
      }
      const label = t(key);
      items.push({
        path: item.path,
        title: label === key ? rawTitle || key : label,
      });
    }
    return items;
  });

  // 响应式检测
  const handleResize = () => {
    isMobile.value = window.innerWidth <= 992;
  };

  // ========== 待审批红点 ==========
  // 数量由站内通知中心轮询时同步到共享状态，这里只读，不再单独轮询同一接口
  const { pendingApprovalCount } = useApprovalBadge();

  /** 跳转审批中心 */
  const goApprovals = () => {
    router.push({ path: '/deploy/approvals' });
  };

  onMounted(() => {
    isInit.value = true;
    handleResize();
    window.addEventListener('resize', handleResize);
  });

  onUnmounted(() => {
    window.removeEventListener('resize', handleResize);
  });

  // 折叠切换
  const toggleCollapse = () => {
    if (isMobile.value) {
      drawerVisible.value = !drawerVisible.value;
    } else {
      appStore.updateSettings({ menuCollapse: !collapsed.value });
    }
  };

  // 刷新页面
  const handleRefresh = () => {
    isRefreshing.value = true;
    isRouterAlive.value = false;
    nextTick(() => {
      isRouterAlive.value = true;
      isRefreshing.value = false;
    });
  };

  // 回到首页
  const goHome = () => {
    router.push({ path: '/' });
  };

  // ========== 全局快捷键 ==========
  const tabStore = useTabBarStore();

  /** Alt + 数字：切换到第 N 个标签页 */
  const switchToTab = (n: number) => {
    const tag = tabStore.getTabList[n - 1];
    if (tag?.fullPath) {
      router.push(tag.fullPath);
    }
  };

  useGlobalShortcuts([
    // Ctrl/Cmd + Shift + D：新建部署
    {
      key: 'd',
      ctrl: true,
      shift: true,
      handler: () =>
        router.push({ path: '/deploy/list', query: { action: 'create' } }),
    },
    // Ctrl/Cmd + Alt + R：刷新当前页数据（复用标签页重载机制）
    { key: 'r', ctrl: true, alt: true, handler: () => handleRefresh() },
    // Ctrl/Cmd + Shift + N：打开通知中心（触发顶栏铃铛的下拉）
    {
      key: 'n',
      ctrl: true,
      shift: true,
      handler: () => {
        document
          .querySelector<HTMLElement>('.notice-toggle')
          ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      },
    },
    // Alt + 1..9：切换标签页
    ...Array.from({ length: 9 }, (_, i) => ({
      key: String(i + 1),
      alt: true,
      handler: () => switchToTab(i + 1),
    })),
  ]);

  // ========== 个人信息（资料展示与改昵称/改密码见 components/user-profile-drawer.vue） ==========
  const profileDrawerRef = ref<InstanceType<typeof UserProfileDrawer>>();

  /** 打开个人信息抽屉：资料加载由抽屉在自身打开时完成 */
  const goUserInfo = () => {
    profileDrawerRef.value?.open();
  };

  /** 跳转个人 API Token 管理页 */
  const goApiToken = () => {
    router.push('/account/token');
  };

  // 退出登录
  const handleLogout = () => {
    Modal.warning({
      title: t('layout.logout'),
      content: t('layout.logoutConfirm', { name: userName.value }),
      hideCancel: false,
      okText: t('layout.confirm'),
      cancelText: t('layout.cancel'),
      onOk: () => {
        logout();
      },
    });
  };

  // 抽屉菜单
  const drawerCancel = () => {
    drawerVisible.value = false;
  };

  provide('toggleDrawerMenu', () => {
    drawerVisible.value = !drawerVisible.value;
  });
</script>

<style scoped lang="less">
  // 侧栏 Logo 区与顶部操作栏共用同一高度，保证两条底部分隔线水平对齐
  @layout-header-height: 56px;

  .payment-layout {
    width: 100%;
    height: 100vh;
    overflow: hidden;
  }

  // ========== 左侧菜单栏 ==========
  .layout-sider {
    position: fixed;
    top: 0;
    left: 0;
    z-index: 99;
    height: 100vh;
    overflow: hidden;
    border-right: 1px solid var(--color-border-2);
    transition: width 0.2s ease;

    :deep(.arco-layout-sider-children) {
      display: flex;
      flex-direction: column;
      padding: 0;
    }
  }

  .sider-header {
    display: flex;
    align-items: center;
    justify-content: center;
    height: @layout-header-height;
    padding: 0 16px;
    border-bottom: 1px solid var(--color-border-2);

    .logo-link {
      display: flex;
      align-items: center;
      overflow: hidden;
      white-space: nowrap;
      text-decoration: none;
    }

    .logo-img {
      flex-shrink: 0;
      width: 32px;
      height: 32px;
    }

    .logo-text {
      margin-left: 10px;
      color: var(--color-text-1);
      font-weight: 600;
      font-size: 16px;
      white-space: nowrap;
    }
  }

  .sider-menu {
    flex: 1;
    overflow-x: hidden;
    overflow-y: auto;

    &::-webkit-scrollbar {
      width: 4px;
    }

    &::-webkit-scrollbar-thumb {
      background: var(--color-fill-3);
      border-radius: 4px;
    }

    &::-webkit-scrollbar-track {
      background: transparent;
    }
  }

  .sider-footer {
    padding: 12px 16px;
    border-top: 1px solid var(--color-border-2);

    .version-info {
      display: flex;
      align-items: center;
      justify-content: space-between;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  // ========== 右侧内容区 ==========
  .layout-right {
    display: flex;
    flex-direction: column;
    height: 100vh;
    background-color: var(--color-fill-2);
    transition: margin-left 0.2s ease;
  }

  // 顶部操作栏
  .layout-header {
    position: sticky;
    top: 0;
    z-index: 98;
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: space-between;
    height: @layout-header-height;
    padding: 0 25px;
    background-color: var(--color-bg-2);
    border-bottom: 1px solid var(--color-border-2);
  }

  .header-left {
    display: flex;
    align-items: center;
    height: 100%;
  }

  .header-icon {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: auto;
    height: 100%;
    padding: 0 20px;
    color: var(--color-text-2);
    font-size: 16px;
    cursor: pointer;
    transition: color 0.2s;

    &:hover {
      color: var(--color-text-1);
    }
  }

  .theme-toggle {
    font-size: 17px;
  }

  .locale-toggle {
    font-size: 17px;
  }

  .locale-option {
    display: flex;
    gap: 20px;
    align-items: center;
    justify-content: space-between;
    min-width: 100px;

    &-active {
      color: rgb(var(--primary-6));
      font-weight: 500;
    }
  }

  .header-icon-border {
    border-right: 1px solid var(--color-border-2);
    border-left: 1px solid var(--color-border-2);
  }

  .header-breadcrumb {
    margin-left: 20px;
  }

  // 审批入口徽标：红点略上移避免遮挡图标
  .approval-toggle {
    :deep(.arco-badge) {
      line-height: 1;
    }
  }

  .header-right {
    display: flex;
    align-items: center;
    height: 100%;

    // 命令面板/通知中心的触发图标在子组件内，父级 scoped 样式默认命中不到，
    // 这里用 :deep 统一图标尺寸、间距与悬浮态，避免和语言/主题图标挤在一起
    :deep(.header-icon) {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      height: 100%;
      padding: 0 16px;
      color: var(--color-text-2);
      font-size: 17px;
      cursor: pointer;
      transition: color 0.2s;

      &:hover {
        color: var(--color-text-1);
      }
    }
  }

  .user-info {
    display: flex;
    align-items: center;
    height: @layout-header-height;
    padding: 0 20px;
    border-left: 1px solid var(--color-border-2);
    cursor: pointer;
    transition: background-color 0.2s;

    &:hover {
      background-color: var(--color-fill-2);
    }

    .user-name {
      margin: 0 8px;
      color: var(--color-text-1);
      font-size: 14px;
    }
  }

  // 页面主体
  .layout-content {
    flex: 1;
    padding: 24px 20px 20px;
    overflow-y: auto;
    background-color: var(--color-fill-2);
  }

  // 刷新图标旋转
  .icon-rotate {
    animation: rotateAnim 0.3s linear;
  }
  @keyframes rotateAnim {
    from {
      transform: rotate(0deg);
    }

    to {
      transform: rotate(360deg);
    }
  }

  // 个人信息抽屉的样式随 components/user-profile-drawer.vue 迁移（抽屉 teleport 到 body，样式须留在组件顶层）
  // ========== 窄屏适配 ==========
  @media (max-width: @screen-lg) {
    .layout-header {
      padding: 0 8px;
    }

    .header-icon {
      padding: 0 12px;
    }

    .header-right :deep(.header-icon) {
      padding: 0 10px;
    }

    // 窄屏优先保留操作区，面包屑隐藏避免挤压
    .header-breadcrumb {
      display: none;
    }

    .user-info {
      padding: 0 12px;

      .user-name {
        display: none;
      }
    }

    .layout-content {
      padding: 12px;
    }
  }
</style>
