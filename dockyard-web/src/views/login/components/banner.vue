<template>
  <div class="brand-panel">
    <span class="brand-glow glow-1"></span>
    <span class="brand-glow glow-2"></span>
    <span class="brand-grid"></span>

    <div class="brand-content">
      <div class="brand-logo">
        <img class="brand-logo-img" :src="logoSrc" alt="logo" />
        <span class="brand-logo-name">{{ appName }}</span>
      </div>

      <div class="brand-main">
        <h1 class="brand-tagline">{{ t('login.brand.tagline') }}</h1>
        <p class="brand-subtitle">{{ t('login.brand.subtitle') }}</p>

        <ul class="brand-features">
          <li class="brand-feature">
            <span class="feature-icon">
              <svg
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M4.5 16.5c-1.5 1.26-2 5-2 5s3.74-.5 5-2c.71-.84.7-2.13-.09-2.91a2.18 2.18 0 0 0-2.91-.09z" />
                <path d="M12 15l-3-3a22 22 0 0 1 2-3.95A12.88 12.88 0 0 1 22 2c0 2.72-.78 7.5-6 11a22.35 22.35 0 0 1-4 2z" />
                <path d="M9 12H4s.55-3.03 2-4c1.62-1.08 5 0 5 0" />
                <path d="M12 15v5s3.03-.55 4-2c1.08-1.62 0-5 0-5" />
              </svg>
            </span>
            <div class="feature-text">
              <div class="feature-title">{{ t('login.brand.feature1.title') }}</div>
              <div class="feature-desc">{{ t('login.brand.feature1.desc') }}</div>
            </div>
          </li>
          <li class="brand-feature">
            <span class="feature-icon">
              <svg
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
              </svg>
            </span>
            <div class="feature-text">
              <div class="feature-title">{{ t('login.brand.feature2.title') }}</div>
              <div class="feature-desc">{{ t('login.brand.feature2.desc') }}</div>
            </div>
          </li>
          <li class="brand-feature">
            <span class="feature-icon">
              <svg
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
                <path d="M9 12l2 2 4-4" />
              </svg>
            </span>
            <div class="feature-text">
              <div class="feature-title">{{ t('login.brand.feature3.title') }}</div>
              <div class="feature-desc">{{ t('login.brand.feature3.desc') }}</div>
            </div>
          </li>
        </ul>
      </div>

      <div class="brand-foot">{{ t('login.brand.footnote') }}</div>
    </div>
  </div>
</template>

<script lang="ts" setup>
  import { useI18n } from 'vue-i18n';
  import logoSrc from '@/assets/logo.svg?url';

  const { t } = useI18n();
  const appName = import.meta.env.VITE_APP_NAME || '部署管理平台';
</script>

<style lang="less" scoped>
  .brand-panel {
    position: relative;
    display: flex;
    flex-direction: column;
    padding: 46px 42px;
    overflow: hidden;
    color: #fff;
    background: linear-gradient(145deg, #4f46e5 0%, #6d28d9 45%, #0891b2 100%);

    // 顶部聚光，增加纵深
    &::after {
      content: '';
      position: absolute;
      top: -160px;
      left: 50%;
      width: 560px;
      height: 560px;
      transform: translateX(-50%);
      background: radial-gradient(circle, rgba(255, 255, 255, 0.22) 0%, transparent 62%);
      pointer-events: none;
    }
  }

  .brand-glow {
    position: absolute;
    border-radius: 50%;
    filter: blur(60px);
    opacity: 0.65;
    pointer-events: none;
  }

  .glow-1 {
    top: -80px;
    right: -70px;
    width: 280px;
    height: 280px;
    background: #22d3ee;
    animation: glow-float 12s ease-in-out infinite;
  }

  .glow-2 {
    bottom: -90px;
    left: -60px;
    width: 260px;
    height: 260px;
    background: #a78bfa;
    animation: glow-float 16s ease-in-out infinite reverse;
  }

  .brand-grid {
    position: absolute;
    inset: 0;
    background-image:
      linear-gradient(rgba(255, 255, 255, 0.09) 1px, transparent 1px),
      linear-gradient(90deg, rgba(255, 255, 255, 0.09) 1px, transparent 1px);
    background-size: 30px 30px;
    opacity: 0.5;
    -webkit-mask-image: radial-gradient(circle at 28% 26%, #000 0%, transparent 72%);
    mask-image: radial-gradient(circle at 28% 26%, #000 0%, transparent 72%);
  }

  .brand-content {
    position: relative;
    z-index: 1;
    display: flex;
    flex: 1;
    flex-direction: column;
  }

  .brand-logo {
    display: inline-flex;
    align-items: center;
    gap: 10px;

    &-img {
      width: 34px;
      height: 34px;
      filter: drop-shadow(0 2px 8px rgba(0, 0, 0, 0.25));
    }

    &-name {
      font-weight: 600;
      font-size: 19px;
      letter-spacing: 0.5px;
    }
  }

  .brand-main {
    margin-top: auto;
    margin-bottom: auto;
    padding: 28px 0;
  }

  .brand-tagline {
    margin: 0 0 12px;
    font-weight: 700;
    font-size: 30px;
    line-height: 1.32;
    letter-spacing: 0.3px;
    text-shadow: 0 2px 18px rgba(0, 0, 0, 0.18);
  }

  .brand-subtitle {
    margin: 0 0 28px;
    color: rgba(255, 255, 255, 0.82);
    font-size: 14px;
    line-height: 1.7;
  }

  .brand-features {
    display: flex;
    flex-direction: column;
    gap: 18px;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .brand-feature {
    display: flex;
    align-items: flex-start;
    gap: 12px;
  }

  .feature-icon {
    display: flex;
    flex: 0 0 auto;
    align-items: center;
    justify-content: center;
    width: 38px;
    height: 38px;
    color: #fff;
    background: rgba(255, 255, 255, 0.16);
    border: 1px solid rgba(255, 255, 255, 0.24);
    border-radius: 10px;
    backdrop-filter: blur(6px);

    svg {
      width: 20px;
      height: 20px;
    }
  }

  .feature-title {
    font-weight: 600;
    font-size: 15px;
  }

  .feature-desc {
    margin-top: 3px;
    color: rgba(255, 255, 255, 0.72);
    font-size: 13px;
    line-height: 1.5;
  }

  .brand-foot {
    color: rgba(255, 255, 255, 0.6);
    font-size: 12px;
    letter-spacing: 1px;
  }

  @keyframes glow-float {
    0%,
    100% {
      transform: translate(0, 0);
    }
    50% {
      transform: translate(-24px, 24px);
    }
  }
</style>
