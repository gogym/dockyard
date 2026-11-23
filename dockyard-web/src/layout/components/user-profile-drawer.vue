<template>
  <!-- 个人信息抽屉：资料展示与改昵称/改密码；退出登录的确认与流程仍由布局统一处理 -->
  <a-drawer
    v-model:visible="drawerVisible"
    :title="t('layout.userInfo')"
    :width="420"
    :footer="false"
    unmount-on-close
  >
    <div class="user-info-drawer">
      <!-- 身份卡 -->
      <div class="profile-card">
        <div class="profile-card-glow"></div>
        <a-tooltip :content="t('layout.profile.refresh')">
          <span class="profile-refresh" @click="loadProfile">
            <icon-refresh :class="{ 'icon-rotate': loading }" />
          </span>
        </a-tooltip>
        <a-avatar
          :size="72"
          :style="{ backgroundColor: avatarColor }"
          class="profile-avatar"
        >
          {{ avatarText }}
        </a-avatar>
        <div class="profile-name">{{ profile?.nickname || userName }}</div>
        <div class="profile-account">
          <span class="profile-account-text">{{
            profile?.account || userStore.account || '-'
          }}</span>
          <a-tooltip :content="t('layout.profile.copy')">
            <span class="profile-copy" @click="copyAccount">
              <icon-copy />
            </span>
          </a-tooltip>
        </div>
        <div class="profile-tags">
          <a-tag
            v-for="roleName in roleNames"
            :key="roleName"
            :color="profile?.superAdmin ? 'red' : 'arcoblue'"
            size="small"
          >
            {{ roleName }}
          </a-tag>
          <a-tag
            v-if="profile && profile.status === 0"
            color="gray"
            size="small"
          >
            {{ t('layout.profile.disabled') }}
          </a-tag>
        </div>
      </div>

      <!-- 资料明细 + 操作 -->
      <a-spin :loading="loading" class="profile-body">
        <a-descriptions :column="1" bordered size="medium">
          <a-descriptions-item :label="t('layout.account')">
            {{ profile?.account || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('layout.nickname')">
            {{ profile?.nickname || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('layout.profile.role')">
            {{ roleNames.length ? roleNames.join(' / ') : '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('layout.profile.permissions')">
            {{ permissionSummary }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('layout.profile.lastLogin')">
            {{ profile?.lastLoginAt || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('common.createdAt')">
            {{ profile?.createdAt || '-' }}
          </a-descriptions-item>
        </a-descriptions>

        <div class="profile-actions">
          <a-button
            long
            :disabled="profile?.superAdmin"
            @click="openNicknameModal"
          >
            <template #icon><icon-edit /></template>
            {{ t('layout.profile.editNickname') }}
          </a-button>
          <a-button
            long
            :disabled="profile?.superAdmin"
            @click="openPasswordModal"
          >
            <template #icon><icon-lock /></template>
            {{ t('layout.profile.changePassword') }}
          </a-button>
          <a-button long status="danger" @click="emit('logout')">
            <template #icon><icon-export /></template>
            {{ t('layout.logout') }}
          </a-button>
        </div>
        <div class="profile-hint">{{ t('layout.profile.hint') }}</div>
      </a-spin>
    </div>
  </a-drawer>

  <!-- 修改昵称 -->
  <a-modal
    v-model:visible="nicknameModalVisible"
    :title="t('layout.profile.nicknameTitle')"
    :on-before-ok="submitNickname"
    :ok-loading="nicknameSubmitting"
    :ok-text="t('layout.confirm')"
    :cancel-text="t('layout.cancel')"
    width="420px"
    unmount-on-close
  >
    <a-form ref="nicknameFormRef" :model="nicknameForm" layout="vertical">
      <a-form-item
        field="nickname"
        :label="t('layout.profile.nicknameLabel')"
        :rules="nicknameRules"
      >
        <a-input
          v-model="nicknameForm.nickname"
          :placeholder="t('layout.profile.nicknamePlaceholder')"
          :max-length="64"
          show-word-limit
          allow-clear
        />
      </a-form-item>
    </a-form>
  </a-modal>

  <!-- 修改密码 -->
  <a-modal
    v-model:visible="passwordModalVisible"
    :title="t('layout.profile.passwordTitle')"
    :on-before-ok="submitPassword"
    :ok-loading="passwordSubmitting"
    :ok-text="t('layout.confirm')"
    :cancel-text="t('layout.cancel')"
    width="440px"
    unmount-on-close
  >
    <a-form ref="passwordFormRef" :model="passwordForm" layout="vertical">
      <a-form-item
        field="oldPassword"
        :label="t('layout.profile.oldPassword')"
        :rules="passwordRules.oldPassword"
      >
        <a-input-password
          v-model="passwordForm.oldPassword"
          :placeholder="t('layout.profile.oldPasswordPlaceholder')"
          allow-clear
        />
      </a-form-item>
      <a-form-item
        field="newPassword"
        :label="t('layout.profile.newPassword')"
        :rules="passwordRules.newPassword"
      >
        <a-input-password
          v-model="passwordForm.newPassword"
          :placeholder="t('layout.profile.newPasswordPlaceholder')"
          allow-clear
        />
      </a-form-item>
      <a-form-item
        field="confirmPassword"
        :label="t('layout.profile.confirmPassword')"
        :rules="passwordRules.confirmPassword"
      >
        <a-input-password
          v-model="passwordForm.confirmPassword"
          :placeholder="t('layout.profile.confirmPasswordPlaceholder')"
          allow-clear
        />
      </a-form-item>
    </a-form>
  </a-modal>
</template>

<script lang="ts" setup>
  import { computed, reactive, ref } from 'vue';
  import { useRouter } from 'vue-router';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import type { FieldRule, FormInstance } from '@arco-design/web-vue';
  import { useUserStore } from '@/store';
  import { hashColor } from '@/utils';
  import { copyToClipboard } from '@/utils/clipboard';
  import { sha256Hex } from '@/utils/password';
  import {
    getUserProfile,
    updateUserNickname,
    changeUserPassword,
    type UserProfile,
  } from '@/api/user';

  /** 退出登录只需发起：确认弹窗、登出请求与跳转都在布局侧，避免两处各写一套 */
  const emit = defineEmits<{ (e: 'logout'): void }>();

  const { t } = useI18n();
  const router = useRouter();
  const userStore = useUserStore();

  const drawerVisible = ref(false);
  const profile = ref<UserProfile | null>(null);
  const loading = ref(false);
  const nicknameModalVisible = ref(false);
  const passwordModalVisible = ref(false);
  const nicknameSubmitting = ref(false);
  const passwordSubmitting = ref(false);
  const nicknameFormRef = ref<FormInstance>();
  const passwordFormRef = ref<FormInstance>();
  const nicknameForm = reactive({ nickname: '' });
  const passwordForm = reactive({
    oldPassword: '',
    newPassword: '',
    confirmPassword: '',
  });

  // 身份卡展示的昵称/头像与顶栏同源（都取自 userStore），故此处独立推导而不依赖父级传参
  const userName = computed(
    () => userStore.name || userStore.account || t('layout.defaultUser')
  );
  const avatarText = computed(() =>
    (userName.value || '?').charAt(0).toUpperCase()
  );
  const avatarColor = computed(() => hashColor(userStore.account || 'default'));

  // 角色展示：超级管理员统一显示为「超级管理员」，其余用角色名（未加载时兜底用 store 编码）
  const roleNames = computed(() => {
    if (profile.value?.superAdmin) {
      return [t('layout.profile.superAdmin')];
    }
    const names = profile.value?.roleNames;
    if (names && names.length) {
      return names;
    }
    return userStore.roles;
  });

  // 权限摘要：超级管理员直接展示「全部权限」，否则展示权限点数量
  const permissionSummary = computed(() => {
    if (!profile.value) {
      return '-';
    }
    if (profile.value.superAdmin || profile.value.permissions.includes('*')) {
      return t('layout.profile.allPermissions');
    }
    return t('layout.profile.permissionCount', {
      count: profile.value.permissions.length,
    });
  });

  const nicknameRules = computed<FieldRule[]>(() => [
    { required: true, message: t('layout.profile.nicknameRequired') },
    { maxLength: 64, message: t('layout.profile.nicknameMax') },
  ]);

  // 密码规则：长度 + 新旧不同 + 两次一致（用 computed 保证语言切换后提示同步）
  const passwordRules = computed(() => ({
    oldPassword: [
      { required: true, message: t('layout.profile.oldPasswordRequired') },
    ] as FieldRule[],
    newPassword: [
      { required: true, message: t('layout.profile.newPasswordRequired') },
      {
        minLength: 6,
        maxLength: 32,
        message: t('layout.profile.passwordLength'),
      },
      {
        validator: (value: unknown, callback: (error?: string) => void) => {
          if (value && value === passwordForm.oldPassword) {
            callback(t('layout.profile.passwordSame'));
            return;
          }
          callback();
        },
      },
    ] as FieldRule[],
    confirmPassword: [
      { required: true, message: t('layout.profile.confirmPasswordRequired') },
      {
        validator: (value: unknown, callback: (error?: string) => void) => {
          if (value !== passwordForm.newPassword) {
            callback(t('layout.profile.passwordMismatch'));
            return;
          }
          callback();
        },
      },
    ] as FieldRule[],
  }));

  /** 加载个人资料 */
  const loadProfile = async () => {
    loading.value = true;
    try {
      const res = await getUserProfile();
      profile.value = res.data;
    } catch {
      // 错误提示已由响应拦截器统一弹出，此处仅清理旧数据
      profile.value = null;
    } finally {
      loading.value = false;
    }
  };

  /** 打开修改昵称弹窗，默认带入当前昵称 */
  const openNicknameModal = () => {
    nicknameForm.nickname = profile.value?.nickname || userStore.name || '';
    nicknameModalVisible.value = true;
  };

  /** 打开修改密码弹窗，清空上次输入 */
  const openPasswordModal = () => {
    passwordForm.oldPassword = '';
    passwordForm.newPassword = '';
    passwordForm.confirmPassword = '';
    passwordModalVisible.value = true;
  };

  /** 提交昵称修改：返回 false 时弹窗不关闭 */
  const submitNickname = async () => {
    const errors = await nicknameFormRef.value?.validate();
    if (errors) {
      return false;
    }
    const nickname = nicknameForm.nickname.trim();
    if (!nickname) {
      return false;
    }
    nicknameSubmitting.value = true;
    try {
      await updateUserNickname(nickname);
      Message.success(t('layout.profile.nicknameUpdated'));
      if (profile.value) {
        profile.value.nickname = nickname;
      }
      // 顶部用户名来自 store 缓存，同步刷新
      userStore.setInfo({ name: nickname });
      return true;
    } catch {
      // 错误提示已由响应拦截器统一弹出，保持弹窗打开便于重试
      return false;
    } finally {
      nicknameSubmitting.value = false;
    }
  };

  /** 提交密码修改：旧密码/新密码均按协议传 sha256 摘要 */
  const submitPassword = async () => {
    const errors = await passwordFormRef.value?.validate();
    if (errors) {
      return false;
    }
    passwordSubmitting.value = true;
    try {
      await changeUserPassword({
        oldPassword: sha256Hex(passwordForm.oldPassword),
        newPassword: sha256Hex(passwordForm.newPassword),
      });
      Message.success(t('layout.profile.passwordUpdated'));
      // 后端改密即作废该用户全部已签发 Token（含本次会话），留在原页只会让下一个请求 401。
      // 只清本地会话并回登录页，不调 /auth/logout——那个 Token 服务端已经不再认了
      userStore.logoutCallBack();
      router.push({ name: 'login' });
      return true;
    } catch {
      return false;
    } finally {
      passwordSubmitting.value = false;
    }
  };

  /** 一键复制账号 */
  const copyAccount = async () => {
    const account = profile.value?.account || userStore.account || '';
    if (!account) {
      return;
    }
    try {
      await copyToClipboard(account);
      Message.success(t('layout.profile.copied'));
    } catch {
      Message.error(t('layout.profile.copyFailed'));
    }
  };

  /** 供父级以 ref 调用：每次打开都取最新资料，避免展示过期的角色/权限 */
  const open = () => {
    drawerVisible.value = true;
    loadProfile();
  };

  defineExpose({ open });
</script>

<style scoped lang="less">
  // 抽屉与弹窗 teleport 到 body，样式必须留在顶层，嵌在布局根类下不会命中
  .user-info-drawer {
    // 身份卡：头像 + 昵称 + 账号 + 角色标签
    .profile-card {
      position: relative;
      display: flex;
      flex-direction: column;
      align-items: center;
      margin-bottom: 16px;
      padding: 24px 20px 20px;
      overflow: hidden;
      background: linear-gradient(
        160deg,
        rgb(var(--primary-6) 0.16) 0%,
        rgb(var(--primary-6) 0.04) 55%,
        transparent 100%
      );
      border: 1px solid var(--color-border-2);
      border-radius: 14px;

      .profile-card-glow {
        position: absolute;
        top: -90px;
        right: -70px;
        width: 220px;
        height: 220px;
        background: radial-gradient(
          circle,
          rgb(124 58 237 / 26%),
          transparent 70%
        );
        pointer-events: none;
      }

      .profile-avatar {
        position: relative;
        font-weight: 600;
        font-size: 26px;
        box-shadow: 0 10px 24px -12px rgb(0 0 0 / 45%);
      }

      .profile-refresh {
        position: absolute;
        top: 12px;
        right: 14px;
        display: inline-flex;
        align-items: center;
        justify-content: center;
        width: 26px;
        height: 26px;
        color: var(--color-text-3);
        font-size: 14px;
        border-radius: 8px;
        cursor: pointer;
        transition: all 0.2s;

        &:hover {
          color: rgb(var(--primary-6));
          background-color: rgb(var(--primary-6) 0.1);
        }
      }

      .profile-name {
        position: relative;
        margin-top: 12px;
        color: var(--color-text-1);
        font-weight: 600;
        font-size: 17px;
      }

      .profile-account {
        position: relative;
        display: flex;
        gap: 6px;
        align-items: center;
        margin-top: 4px;
        color: var(--color-text-3);
        font-size: 13px;

        .profile-copy {
          display: inline-flex;
          align-items: center;
          padding: 2px 4px;
          font-size: 13px;
          border-radius: 6px;
          cursor: pointer;
          transition: all 0.2s;

          &:hover {
            color: rgb(var(--primary-6));
            background-color: rgb(var(--primary-6) 0.1);
          }
        }
      }

      .profile-tags {
        position: relative;
        display: flex;
        flex-wrap: wrap;
        gap: 6px;
        justify-content: center;
        margin-top: 12px;

        .arco-tag {
          border-radius: 6px;
        }
      }
    }

    // 资料明细：收紧标签列宽，避免长文案把值列挤压变形
    .profile-body {
      display: block;

      :deep(.arco-descriptions-item-label) {
        width: 84px;
        color: var(--color-text-3);
        white-space: nowrap;
      }
    }

    .profile-actions {
      display: flex;
      flex-direction: column;
      gap: 10px;
      margin-top: 18px;
    }

    .profile-hint {
      margin-top: 14px;
      color: var(--color-text-3);
      font-size: 12px;
      line-height: 1.6;
      text-align: center;
    }
  }

  // scoped 样式不跨组件，刷新态的旋转动画在此各自声明一份
  .icon-rotate {
    animation: profileRefreshSpin 0.3s linear;
  }

  @keyframes profileRefreshSpin {
    from {
      transform: rotate(0deg);
    }

    to {
      transform: rotate(360deg);
    }
  }
</style>
