<template>
  <div class="login-form-wrapper">
    <div class="login-form-head">
      <div class="login-form-mobile-brand">
        <img class="mobile-logo" :src="logoSrc" alt="logo" />
        <span>{{ appName }}</span>
      </div>
      <div class="login-form-title">{{ t('login.form.welcome') }}</div>
      <div class="login-form-sub-title">{{ t('login.form.subWelcome') }}</div>
    </div>

    <a-form
      ref="loginForm"
      :model="userInfo"
      class="login-form"
      layout="vertical"
      @submit="handleSubmit"
    >
      <a-form-item
        field="account"
        :rules="[{ required: true, message: $t('login.form.userName.errMsg') }]"
        :validate-trigger="['change', 'blur']"
        hide-label
      >
        <a-input
          v-model="userInfo.account"
          class="login-input"
          :placeholder="$t('login.form.userName.placeholder')"
          autocomplete="username"
          allow-clear
        >
          <template #prefix>
            <icon-user />
          </template>
        </a-input>
      </a-form-item>
      <a-form-item
        field="password"
        :rules="[{ required: true, message: $t('login.form.password.errMsg') }]"
        :validate-trigger="['change', 'blur']"
        hide-label
      >
        <a-input-password
          v-model="userInfo.password"
          class="login-input"
          :placeholder="$t('login.form.password.placeholder')"
          autocomplete="current-password"
          allow-clear
        >
          <template #prefix>
            <icon-lock />
          </template>
        </a-input-password>
      </a-form-item>

      <div class="login-form-password-actions">
        <a-checkbox
          :model-value="loginConfig.rememberAccount"
          @change="setRememberAccount as any"
        >
          {{ $t('login.form.rememberAccount') }}
        </a-checkbox>
        <a-link>{{ $t('login.form.forgetPassword') }}</a-link>
      </div>

      <a-button
        type="primary"
        html-type="submit"
        long
        class="login-submit"
        :loading="loading"
      >
        {{ $t('login.form.login') }}
      </a-button>
    </a-form>

    <SliderCaptcha
      :visible="showCaptcha"
      @success="onCaptchaSuccess"
      @close="showCaptcha = false"
    />
  </div>
</template>

<script lang="ts" setup>
  import { ref, reactive } from 'vue';
  import { useRouter } from 'vue-router';
  import { Message } from '@arco-design/web-vue';
  import { ValidatedError } from '@arco-design/web-vue/es/form/interface';
  import { useI18n } from 'vue-i18n';
  import { useStorage } from '@vueuse/core';
  import { useUserStore } from '@/store';
  import useLoading from '@/hooks/loading';
  import type { LoginData } from '@/api/auth';
  import { sha256Hex } from '@/utils/password';
  import logoSrc from '@/assets/logo.svg?url';
  import SliderCaptcha from './slider-captcha.vue';

  const router = useRouter();
  const { t } = useI18n();
  const showCaptcha = ref(false);
  const { loading, setLoading } = useLoading();
  const userStore = useUserStore();

  // 应用名称（移动端品牌栏使用）
  const appName = import.meta.env.VITE_APP_NAME || '部署管理平台';

  // 记住账号：仅缓存账号，明文密码禁止写入 localStorage。
  // 老版本曾在 login-config.password 字段中存过明文，这里主动清理历史遗留，
  // 避免浏览器磁盘里继续留存旧口令。
  const legacyStorageKey = 'login-config';
  try {
    const legacyRaw = localStorage.getItem(legacyStorageKey);
    if (legacyRaw) {
      const legacy = JSON.parse(legacyRaw) as Record<string, unknown>;
      if (
        Object.prototype.hasOwnProperty.call(legacy, 'password') ||
        Object.prototype.hasOwnProperty.call(legacy, 'rememberPassword')
      ) {
        delete legacy.password;
        // 字段重命名：rememberPassword -> rememberAccount，保留原布尔值
        if (typeof legacy.rememberPassword === 'boolean') {
          legacy.rememberAccount = legacy.rememberPassword;
        }
        delete legacy.rememberPassword;
        localStorage.setItem(legacyStorageKey, JSON.stringify(legacy));
      }
    }
  } catch {
    // localStorage 不可用或数据损坏时忽略，交给 useStorage 走默认值
  }

  const loginConfig = useStorage('login-config', {
    rememberAccount: true,
    account: '',
  });
  const userInfo = reactive({
    account: loginConfig.value.account,
    password: '',
  });

  // 表单校验通过后暂存表单值，待滑块验证通过后自动登录
  const pendingValues = ref<Record<string, any> | null>(null);

  const handleSubmit = async ({
    errors,
    values,
  }: {
    errors: Record<string, ValidatedError> | undefined;
    values: Record<string, any>;
  }) => {
    if (loading.value) {
      return;
    }
    if (errors) {
      return;
    }
    // 每次登录都先弹出滑块验证码，通过后自动提交登录
    pendingValues.value = values;
    showCaptcha.value = true;
  };

  async function doLogin(
    values: Record<string, any>,
    captchaId: string,
    captchaX: number
  ) {
    setLoading(true);
    try {
      const loginData: LoginData = {
        account: values.account,
        password: await sha256Hex(values.password),
        clientType: 'jenkins',
        captchaId,
        captchaX,
      };

      // 1. 登录获取 Token
      await userStore.login(loginData);

      // 2. 获取用户信息
      await userStore.info();

      Message.success(t('login.form.login.success'));

      const { rememberAccount } = loginConfig.value;
      loginConfig.value.account = rememberAccount ? values.account : '';

      // 3. 跳转
      const { redirect, ...othersQuery } = router.currentRoute.value.query;
      router.push({
        path: '/',
        query: { ...othersQuery },
        replace: true,
      });
    } catch (err) {
      Message.error((err as Error).message || '登录失败');
    } finally {
      setLoading(false);
    }
  }

  function onCaptchaSuccess(captchaId: string, captchaX: number) {
    showCaptcha.value = false;
    const values = pendingValues.value;
    pendingValues.value = null;
    if (values) {
      doLogin(values, captchaId, captchaX);
    }
  }

  function setRememberAccount(value: boolean) {
    loginConfig.value.rememberAccount = value;
  }
</script>

<style lang="less" scoped>
  .login-form-wrapper {
    width: 100%;
    max-width: 380px;
  }

  .login-form-head {
    margin-bottom: 28px;
  }

  .login-form-mobile-brand {
    display: none;
    gap: 8px;
    align-items: center;
    margin-bottom: 22px;
    color: var(--color-text-1);
    font-weight: 600;
    font-size: 17px;

    .mobile-logo {
      width: 28px;
      height: 28px;
    }
  }

  .login-form-title {
    color: var(--color-text-1);
    font-weight: 700;
    font-size: 26px;
    line-height: 1.3;
  }

  .login-form-sub-title {
    margin-top: 8px;
    color: var(--color-text-3);
    font-size: 14px;
    line-height: 1.6;
  }

  .login-form {
    :deep(.arco-form-item) {
      margin-bottom: 16px;
    }

    // 输入框：加大、圆角、填充底色，聚焦时高亮描边
    :deep(.arco-input-wrapper) {
      height: 46px;
      padding: 0 14px;
      background: var(--color-fill-1);
      border: 1px solid transparent;
      border-radius: 10px;
      transition: background 0.2s, border-color 0.2s, box-shadow 0.2s;

      &:hover {
        background: var(--color-fill-2);
      }

      &.arco-input-focus {
        background: var(--color-bg-2);
        border-color: rgb(var(--primary-6));
        box-shadow: 0 0 0 3px rgb(var(--primary-6) 0.12);
      }

      .arco-input-prefix {
        color: var(--color-text-3);
        font-size: 16px;
      }
    }
  }

  .login-form-password-actions {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: 4px 0 22px;
  }

  .login-submit {
    height: 46px;
    font-weight: 500;
    font-size: 15px;
    letter-spacing: 2px;
    background: linear-gradient(135deg, #4f46e5 0%, #7c3aed 55%, #06b6d4 100%);
    border: none;
    border-radius: 10px;
    box-shadow: 0 12px 26px -10px rgb(79 70 229 / 70%);
    transition: filter 0.2s, transform 0.06s;

    &:hover {
      filter: brightness(1.06);
    }

    &:active {
      transform: translateY(1px);
    }
  }

  @media (max-width: 860px) {
    .login-form-mobile-brand {
      display: flex;
    }
  }
</style>
