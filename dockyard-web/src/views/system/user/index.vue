<template>
  <div class="system-user">
    <a-card class="general-card" :title="t('systemUser.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-input
          v-model="query.account"
          :placeholder="t('systemUser.accountPlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-input
          v-model="query.nickname"
          :placeholder="t('systemUser.nicknamePlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-select
          v-model="query.status"
          :placeholder="t('systemUser.statusPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option :value="1">{{ t('systemUser.statusEnabled') }}</a-option>
          <a-option :value="0">{{ t('systemUser.statusDisabled') }}</a-option>
        </a-select>
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('systemUser.search') }}
        </a-button>
        <a-button @click="resetQuery">
          <template #icon><icon-refresh /></template>
          {{ t('systemUser.reset') }}
        </a-button>
        <a-button
          v-permission="['user:edit']"
          type="primary"
          status="success"
          @click="openCreate"
        >
          <template #icon><icon-plus /></template>
          {{ t('systemUser.create') }}
        </a-button>
      </div>

      <a-alert type="info" style="margin-bottom: 12px">{{
        t('systemUser.superAdminTip')
      }}</a-alert>

      <!-- 表格 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :scroll="{ x: 1200 }"
        row-key="id"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            :title="t('systemUser.colAccount')"
            data-index="account"
            :width="160"
            align="center"
          />
          <a-table-column
            :title="t('systemUser.colNickname')"
            data-index="nickname"
            :width="160"
            align="center"
          />
          <a-table-column
            :title="t('systemUser.colRoles')"
            :width="220"
            align="center"
          >
            <template #cell="{ record }">
              <a-space wrap>
                <a-tag
                  v-for="name in record.roleNames"
                  :key="name"
                  color="arcoblue"
                  >{{ name }}</a-tag
                >
                <span v-if="!record.roleNames || record.roleNames.length === 0"
                  >-</span
                >
              </a-space>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('systemUser.colStatus')"
            :width="100"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('systemUser.statusEnabled')"
                :label-off="t('systemUser.statusDisabled')"
              />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('systemUser.colLastLogin')"
            :width="180"
            align="center"
          >
            <template #cell="{ record }">{{
              formatDateTime(record.lastLoginAt, t('systemUser.neverLogin'))
            }}</template>
          </a-table-column>
          <a-table-column
            :title="t('systemUser.colRemark')"
            data-index="remark"
            ellipsis
            tooltip
            align="center"
          />
          <a-table-column
            :title="t('systemUser.colCreatedAt')"
            :width="180"
            align="center"
          >
            <template #cell="{ record }">{{
              formatDateTime(record.createdAt)
            }}</template>
          </a-table-column>
          <a-table-column
            :title="t('systemUser.colOperation')"
            :width="240"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <a-button
                v-if="has(['user:edit'])"
                size="mini"
                type="text"
                @click="openEdit(record)"
              >
                {{ t('systemUser.edit') }}
              </a-button>
              <a-button
                v-if="has(['user:edit'])"
                size="mini"
                type="text"
                @click="openReset(record)"
              >
                {{ t('systemUser.resetPassword') }}
              </a-button>
              <a-button
                v-if="has(['user:delete'])"
                size="mini"
                type="text"
                status="danger"
                @click="onConfirmDelete(record)"
              >
                {{ t('systemUser.delete') }}
              </a-button>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('systemUser.emptyTitle')"
            :description="t('systemUser.emptyDesc')"
          >
            <a-button
              v-if="has(['user:edit'])"
              type="primary"
              size="small"
              @click="openCreate"
            >
              {{ t('systemUser.create') }}
            </a-button>
          </EmptyState>
        </template>
      </a-table>
    </a-card>

    <!-- 新增/编辑抽屉 -->
    <a-drawer
      v-model:visible="drawerVisible"
      :title="isEdit ? t('systemUser.editTitle') : t('systemUser.createTitle')"
      :width="480"
      unmount-on-close
    >
      <a-form ref="formRef" :model="form" layout="vertical">
        <a-form-item
          field="account"
          :label="t('systemUser.account')"
          :rules="[
            { required: true, message: t('systemUser.accountRequired') },
          ]"
        >
          <a-input v-model="form.account" :max-length="64" :disabled="isEdit" />
        </a-form-item>
        <a-form-item
          field="nickname"
          :label="t('systemUser.nickname')"
          :rules="[
            { required: true, message: t('systemUser.nicknameRequired') },
          ]"
        >
          <a-input v-model="form.nickname" :max-length="64" />
        </a-form-item>
        <a-form-item
          field="password"
          :label="t('systemUser.password')"
          :rules="passwordRules"
          :help="isEdit ? t('systemUser.passwordEditHint') : undefined"
        >
          <a-input-password
            v-model="form.password"
            :max-length="64"
            placeholder="******"
          />
        </a-form-item>
        <a-form-item
          v-if="!isEdit"
          field="confirmPassword"
          :label="t('systemUser.confirmPassword')"
          :rules="confirmRules"
        >
          <a-input-password
            v-model="form.confirmPassword"
            :max-length="64"
            placeholder="******"
          />
        </a-form-item>
        <a-form-item
          field="roleIds"
          :label="t('systemUser.roles')"
          :rules="[{ required: true, message: t('systemUser.rolesRequired') }]"
        >
          <a-select
            v-model="form.roleIds"
            multiple
            :max-tag-count="3"
            allow-clear
          >
            <a-option
              v-for="role in roleOptions"
              :key="role.id"
              :value="role.id"
            >
              {{ role.name }}（{{ role.code }}）
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item field="status" :label="t('systemUser.status')">
          <a-switch
            v-model="form.statusEnabled"
            :checked-value="true"
            :unchecked-value="false"
          />
        </a-form-item>
        <a-form-item field="remark" :label="t('systemUser.remark')">
          <a-textarea
            v-model="form.remark"
            :max-length="255"
            :auto-size="{ minRows: 2, maxRows: 4 }"
          />
        </a-form-item>
      </a-form>
      <template #footer>
        <a-space>
          <a-button @click="drawerVisible = false">{{
            t('systemUser.cancel')
          }}</a-button>
          <a-button type="primary" :loading="saving" @click="onSave">{{
            t('systemUser.save')
          }}</a-button>
        </a-space>
      </template>
    </a-drawer>

    <!-- 重置密码弹窗 -->
    <a-modal
      v-model:visible="resetVisible"
      :title="t('systemUser.resetPasswordTitle')"
      :ok-loading="resetting"
      :ok-text="t('systemUser.confirmReset')"
      :cancel-text="t('systemUser.cancel')"
      unmount-on-close
      @ok="onResetPassword"
    >
      <a-form ref="resetFormRef" :model="resetForm" layout="vertical">
        <a-form-item
          field="password"
          :label="t('systemUser.password')"
          :rules="[
            { required: true, message: t('systemUser.passwordRequired') },
          ]"
        >
          <a-input-password
            v-model="resetForm.password"
            :max-length="64"
            placeholder="******"
          />
        </a-form-item>
        <a-form-item
          field="confirmPassword"
          :label="t('systemUser.confirmPassword')"
          :rules="resetConfirmRules"
        >
          <a-input-password
            v-model="resetForm.confirmPassword"
            :max-length="64"
            placeholder="******"
          />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import { formatDateTime } from '@/utils';
  import useQueryPersist from '@/hooks/query-persist';
  import usePermission from '@/hooks/permission';
  import { sha256Hex } from '@/utils/password';
  import { confirmByInput } from '@/utils/confirm-input';
  import {
    pageUsers,
    saveUser,
    resetUserPassword,
    deleteUser,
    type UserItem,
    type UserSaveData,
  } from '@/api/user';
  import { listEnabledRoles, type RoleItem } from '@/api/role';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const saving = ref(false);
  const resetting = ref(false);
  const drawerVisible = ref(false);
  const resetVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  const tableData = ref<UserItem[]>([]);
  const roleOptions = ref<RoleItem[]>([]);
  const formRef = ref();
  const resetFormRef = ref();

  const query = reactive({
    account: '',
    nickname: '',
    status: undefined as number | undefined,
    pageNum: 1,
    pageSize: 10,
  });
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  useQueryPersist('systemUser', query);

  const defaultForm = () => ({
    account: '',
    nickname: '',
    password: '',
    confirmPassword: '',
    roleIds: [] as Id[],
    remark: '',
    statusEnabled: true,
  });
  const form = reactive(defaultForm());

  const resetForm = reactive({
    password: '',
    confirmPassword: '',
  });

  // 新增时密码必填；编辑时留空表示不修改
  const passwordRules = computed(() =>
    isEdit.value
      ? []
      : [{ required: true, message: t('systemUser.passwordRequired') }]
  );
  const confirmRules = computed(() => [
    { required: true, message: t('systemUser.confirmPasswordRequired') },
    {
      validator: (value: string, callback: (error?: string) => void) => {
        if (value !== form.password) {
          callback(t('systemUser.passwordMismatch'));
        } else {
          callback();
        }
      },
    },
  ]);
  const resetConfirmRules = computed(() => [
    { required: true, message: t('systemUser.confirmPasswordRequired') },
    {
      validator: (value: string, callback: (error?: string) => void) => {
        if (value !== resetForm.password) {
          callback(t('systemUser.passwordMismatch'));
        } else {
          callback();
        }
      },
    },
  ]);

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageUsers({ ...query });
      tableData.value = res.data?.list || [];
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const loadRoles = async () => {
    try {
      const res = await listEnabledRoles();
      roleOptions.value = res.data || [];
    } catch {
      // 请求层已统一提示
    }
  };

  const search = () => {
    query.pageNum = 1;
    loadData();
  };

  const resetQuery = () => {
    query.account = '';
    query.nickname = '';
    query.status = undefined;
    query.pageNum = 1;
    loadData();
  };

  const onPageChange = (page: number) => {
    query.pageNum = page;
    loadData();
  };

  /** 每页条数变更：arco 只发事件、不改 props，pageSize 必须由本组件接住，否则分页器这一项是死控件 */
  const onPageSizeChange = (size: number) => {
    query.pageSize = size;
    query.pageNum = 1;
    pagination.pageSize = size;
    pagination.current = 1;
    loadData();
  };

  const openCreate = () => {
    isEdit.value = false;
    editingId.value = null;
    Object.assign(form, defaultForm());
    drawerVisible.value = true;
  };

  const openEdit = (record: UserItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    Object.assign(form, {
      account: record.account,
      nickname: record.nickname,
      password: '',
      confirmPassword: '',
      roleIds: [...(record.roleIds || [])],
      remark: record.remark || '',
      statusEnabled: record.status === 1,
    });
    drawerVisible.value = true;
  };

  const openReset = (record: UserItem) => {
    editingId.value = record.id;
    resetForm.password = '';
    resetForm.confirmPassword = '';
    resetVisible.value = true;
  };

  const onSave = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return;
    }
    saving.value = true;
    try {
      const data: UserSaveData = {
        id: editingId.value || undefined,
        account: form.account,
        nickname: form.nickname,
        roleIds: form.roleIds,
        remark: form.remark,
        status: form.statusEnabled ? 1 : 0,
      };
      // 编辑时留空表示不修改密码；新增时必填
      if (form.password) {
        data.password = sha256Hex(form.password);
      }
      await saveUser(data);
      Message.success(t('systemUser.saveSuccess'));
      drawerVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  const onResetPassword = async () => {
    const errors = await resetFormRef.value?.validate();
    if (errors) {
      return false;
    }
    if (!editingId.value) {
      return false;
    }
    resetting.value = true;
    try {
      await resetUserPassword(editingId.value, sha256Hex(resetForm.password));
      Message.success(t('systemUser.resetPasswordSuccess'));
      resetVisible.value = false;
    } catch {
      // 请求层已统一提示
    } finally {
      resetting.value = false;
    }
    return true;
  };

  const onDelete = async (record: UserItem) => {
    try {
      await deleteUser(record.id);
      Message.success(t('systemUser.deleteSuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  /** 删除账号不可逆（关联的 token、审计归属一并失效），要求输入账号确认 */
  const onConfirmDelete = async (record: UserItem) => {
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content: t('systemUser.deleteConfirm'),
      keyword: record.account,
    });
    if (ok) {
      await onDelete(record);
    }
  };

  onMounted(() => {
    loadRoles();
    loadData();
  });
</script>

<style scoped lang="less">
  .system-user {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }
</style>
