<template>
  <div class="login-page">
    <!-- 动态背景光斑 -->
    <div class="bg-decor">
      <span class="blob blob-1"></span>
      <span class="blob blob-2"></span>
      <span class="blob blob-3"></span>
    </div>

    <!-- 登录卡片：左品牌 / 右表单 -->
    <div class="login-card">
      <LoginBanner class="login-card__brand" />
      <div class="login-card__form">
        <LoginForm />
      </div>

      <!-- 语言 / 主题切换：贴合卡片右上角 -->
      <div class="card-switches">
        <a-dropdown trigger="click" @select="handleLocaleChange">
          <a-button
            type="secondary"
            size="small"
            shape="circle"
            :title="t('layout.language')"
          >
            <template #icon>
              <icon-language />
            </template>
          </a-button>
          <template #content>
            <a-doption
              v-for="opt in LOCALE_OPTIONS"
              :key="opt.value"
              :value="opt.value"
            >
              <span class="locale-option">
                <span>{{ opt.label }}</span>
                <icon-check v-if="currentLocale === opt.value" />
              </span>
            </a-doption>
          </template>
        </a-dropdown>
        <a-button
          type="secondary"
          size="small"
          shape="circle"
          @click="handleToggleTheme"
        >
          <template #icon>
            <icon-moon-fill v-if="isDark" />
            <icon-sun-fill v-else />
          </template>
        </a-button>
      </div>
    </div>

    <div class="login-footer">© {{ year }} {{ appName }}</div>
  </div>
</template>

<script lang="ts" setup>
  import { watch } from 'vue';
  import { useDark, useToggle } from '@vueuse/core';
  import { useI18n } from 'vue-i18n';
  import { useAppStore } from '@/store';
  import useLocale from '@/hooks/locale';
  import { LOCALE_OPTIONS } from '@/locale';
  import LoginBanner from './components/banner.vue';
  import LoginForm from './components/login-form.vue';

  const appName = import.meta.env.VITE_APP_NAME || '星尘';
  const year = new Date().getFullYear();

  const { t } = useI18n();
  const { currentLocale, changeLocale } = useLocale();

  /** 切换语言（useLocale 内部已做持久化与提示） */
  const handleLocaleChange = (value: unknown) => {
    const locale = String(value || '');
    if (!locale) {
      return;
    }
    changeLocale(locale);
  };

  // 登录页不在主布局内，需自行同步 html lang
  watch(
    currentLocale,
    (locale) => {
      document.documentElement.lang = locale === 'zh-CN' ? 'zh-CN' : 'en';
    },
    { immediate: true }
  );

  const appStore = useAppStore();
  const isDark = useDark({
    selector: 'body',
    attribute: 'arco-theme',
    valueDark: 'dark',
    valueLight: 'light',
    storageKey: 'arco-theme',
    onChanged(dark: boolean) {
      appStore.toggleTheme(dark);
    },
  });
  const toggleTheme = useToggle(isDark);
  const handleToggleTheme = () => {
    toggleTheme();
  };
</script>

<style lang="less" scoped>
  .login-page {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    min-height: 100vh;
    padding: 32px 24px;
    overflow: hidden;
    background:
      radial-gradient(1200px 600px at 12% 0%, #dfe7ff 0%, transparent 55%),
      radial-gradient(900px 700px at 88% 18%, #e0fbff 0%, transparent 50%),
      radial-gradient(1000px 800px at 70% 100%, #efe6ff 0%, transparent 55%),
      #f4f6fb;
    transition: background 0.4s ease;
  }

  // 深色主题背景
  :global(body[arco-theme='dark']) .login-page {
    background:
      radial-gradient(1200px 600px at 12% 0%, #1b2550 0%, transparent 55%),
      radial-gradient(900px 700px at 88% 18%, #0c3b44 0%, transparent 50%),
      radial-gradient(1000px 800px at 70% 100%, #2a1f4d 0%, transparent 55%),
      #070b14;
  }

  .bg-decor {
    position: absolute;
    inset: 0;
    pointer-events: none;

    .blob {
      position: absolute;
      border-radius: 50%;
      filter: blur(70px);
      opacity: 0.55;
      will-change: transform;
    }

    .blob-1 {
      top: -80px;
      left: 6%;
      width: 340px;
      height: 340px;
      background: #7c9dff;
      animation: float-a 14s ease-in-out infinite;
    }

    .blob-2 {
      right: 4%;
      bottom: -60px;
      width: 300px;
      height: 300px;
      background: #67e8f9;
      animation: float-b 18s ease-in-out infinite;
    }

    .blob-3 {
      top: 40%;
      left: 48%;
      width: 260px;
      height: 260px;
      background: #c4b5fd;
      animation: float-a 20s ease-in-out infinite reverse;
    }
  }

  .login-card {
    position: relative;
    z-index: 2;
    display: flex;
    width: 960px;
    max-width: calc(100vw - 48px);
    min-height: 580px;
    overflow: hidden;
    background: var(--color-bg-2);
    border-radius: 26px;
    box-shadow:
      0 50px 100px -35px rgba(30, 41, 59, 0.5),
      0 0 0 1px rgba(255, 255, 255, 0.35) inset;
    animation: card-in 0.6s cubic-bezier(0.22, 1, 0.36, 1) both;

    &__brand {
      flex: 0 0 47%;
    }

    &__form {
      position: relative;
      isolation: isolate;
      display: flex;
      flex: 1 1 auto;
      align-items: center;
      justify-content: center;
      padding: 52px 44px;
      background: var(--color-bg-2);

      // 右上角淡紫光晕，打破纯白区域的单调
      &::before {
        content: '';
        position: absolute;
        inset: 0;
        z-index: -1;
        background: radial-gradient(
          360px 240px at 90% 2%,
          rgba(124, 58, 237, 0.08),
          transparent 70%
        );
        pointer-events: none;
      }
    }
  }

  // 卡片右上角的切换按钮组（下拉面板 teleport 到 body，不受卡片 overflow 裁剪）
  .card-switches {
    position: absolute;
    top: 18px;
    right: 18px;
    z-index: 3;
    display: flex;
    gap: 8px;
  }

  .locale-option {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    width: 100%;
  }

  .login-footer {
    position: absolute;
    bottom: 20px;
    left: 0;
    width: 100%;
    color: var(--color-text-3);
    font-size: 12px;
    text-align: center;
  }

  @keyframes card-in {
    from {
      opacity: 0;
      transform: translateY(24px) scale(0.98);
    }
    to {
      opacity: 1;
      transform: translateY(0) scale(1);
    }
  }

  @keyframes float-a {
    0%,
    100% {
      transform: translate(0, 0);
    }
    50% {
      transform: translate(40px, 30px);
    }
  }

  @keyframes float-b {
    0%,
    100% {
      transform: translate(0, 0);
    }
    50% {
      transform: translate(-40px, -24px);
    }
  }

  @media (max-width: 860px) {
    .login-card {
      flex-direction: column;
      width: 440px;
      min-height: auto;

      &__brand {
        display: none;
      }

      &__form {
        padding: 40px 30px;
      }
    }

    .card-switches {
      top: 12px;
      right: 12px;
    }
  }
</style>
