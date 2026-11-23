<template>
  <div class="credential-list">
    <a-card class="general-card" :title="t('credentialList.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-input
          v-model="query.name"
          :placeholder="t('credentialList.namePlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-select
          v-model="query.type"
          :placeholder="t('credentialList.typePlaceholder')"
          allow-clear
          style="width: 160px"
          @change="search"
        >
          <a-option v-for="item in CREDENTIAL_TYPES" :key="item" :value="item">
            {{ typeLabel(item) }}
          </a-option>
        </a-select>
        <a-select
          v-model="query.status"
          :placeholder="t('credentialList.statusPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option :value="1">{{
            t('credentialList.statusEnabled')
          }}</a-option>
          <a-option :value="0">{{
            t('credentialList.statusDisabled')
          }}</a-option>
        </a-select>
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('credentialList.search') }}
        </a-button>
        <a-button
          v-permission="['credential:edit']"
          type="primary"
          status="success"
          @click="openCreate"
        >
          <template #icon><icon-plus /></template>
          {{ t('credentialList.create') }}
        </a-button>
      </div>

      <!-- 表格 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :scroll="{ x: 1070 }"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            :title="t('credentialList.colName')"
            data-index="name"
            :width="180"
            align="center"
          />
          <a-table-column
            :title="t('credentialList.colType')"
            :width="140"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag :color="TYPE_COLORS[record.type] || 'gray'">{{
                typeLabel(record.type)
              }}</a-tag>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('credentialList.colUsername')"
            :width="160"
            align="center"
          >
            <template #cell="{ record }">{{ record.username || '-' }}</template>
          </a-table-column>
          <a-table-column
            :title="t('credentialList.colSecret')"
            data-index="secretMasked"
            :width="160"
            align="center"
          />
          <a-table-column
            :title="t('credentialList.colStatus')"
            :width="100"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag kind="enabled" :value="record.status" />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('credentialList.colRemark')"
            data-index="remark"
            ellipsis
            tooltip
            align="center"
          />
          <a-table-column
            :title="t('credentialList.colUpdatedAt')"
            data-index="updatedAt"
            :width="170"
            align="center"
          />
          <a-table-column
            :title="t('credentialList.colOperation')"
            :width="160"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <a-button
                v-if="has(['credential:edit'])"
                size="mini"
                type="text"
                @click="openEdit(record)"
                >{{ t('credentialList.edit') }}</a-button
              >
              <a-button
                v-if="has(['credential:delete'])"
                size="mini"
                type="text"
                status="danger"
                @click="onConfirmDelete(record)"
              >
                {{ t('credentialList.delete') }}
              </a-button>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('credentialList.emptyTitle')"
            :description="t('credentialList.emptyDesc')"
          >
            <a-button
              v-if="has(['credential:edit'])"
              type="primary"
              size="small"
              @click="openCreate"
              >{{ t('credentialList.create') }}</a-button
            >
          </EmptyState>
        </template>
      </a-table>
    </a-card>

    <!-- 新增/编辑抽屉 -->
    <a-drawer
      v-model:visible="drawerVisible"
      :title="
        isEdit ? t('credentialList.editTitle') : t('credentialList.createTitle')
      "
      :width="480"
      unmount-on-close
    >
      <a-form ref="formRef" :model="form" layout="vertical">
        <a-form-item
          field="name"
          :label="t('credentialList.colName')"
          :rules="[
            { required: true, message: t('credentialList.nameRequired') },
          ]"
        >
          <a-input
            v-model="form.name"
            :max-length="64"
            placeholder="maven-central-token"
          />
        </a-form-item>
        <a-form-item
          field="type"
          :label="t('credentialList.colType')"
          :rules="[
            { required: true, message: t('credentialList.typeRequired') },
          ]"
        >
          <a-select v-model="form.type">
            <a-option
              v-for="item in CREDENTIAL_TYPES"
              :key="item"
              :value="item"
            >
              {{ typeLabel(item) }}
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          v-if="form.type === 'registry' || form.type === 'username_password'"
          field="username"
          :label="t('credentialList.username')"
          :rules="[
            { required: true, message: t('credentialList.usernameRequired') },
          ]"
        >
          <a-input v-model="form.username" :max-length="128" />
        </a-form-item>
        <a-form-item
          field="secret"
          :label="t('credentialList.secret')"
          :rules="secretRules"
          :help="isEdit ? t('credentialList.secretEditHint') : undefined"
        >
          <a-input-password
            v-model="form.secret"
            :max-length="512"
            :placeholder="t('credentialList.secretPlaceholder')"
          />
        </a-form-item>
        <a-form-item field="status" :label="t('credentialList.colStatus')">
          <a-switch
            v-model="form.statusEnabled"
            :checked-value="true"
            :unchecked-value="false"
          />
        </a-form-item>
        <a-form-item field="remark" :label="t('credentialList.colRemark')">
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
            t('credentialList.cancel')
          }}</a-button>
          <a-button type="primary" :loading="saving" @click="onSave">{{
            t('credentialList.save')
          }}</a-button>
        </a-space>
      </template>
    </a-drawer>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import useQueryPersist from '@/hooks/query-persist';
  import usePermission from '@/hooks/permission';
  import { Message } from '@arco-design/web-vue';
  import {
    CREDENTIAL_TYPES,
    pageCredentials,
    saveCredential,
    deleteCredential,
    type CredentialItem,
    type CredentialSaveData,
  } from '@/api/credential';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import { confirmByInput } from '@/utils/confirm-input';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const saving = ref(false);
  const drawerVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  const tableData = ref<CredentialItem[]>([]);
  const formRef = ref();

  const TYPE_COLORS: Record<string, string> = {
    git_token: 'arcoblue',
    registry: 'purple',
    username_password: 'cyan',
    secret: 'orange',
  };

  const typeLabel = (type: string) => {
    const map: Record<string, string> = {
      git_token: t('credentialList.typeGitToken'),
      registry: t('credentialList.typeRegistry'),
      username_password: t('credentialList.typeUsernamePassword'),
      secret: t('credentialList.typeSecret'),
    };
    return map[type] || type;
  };

  const query = reactive({
    name: '',
    type: undefined as string | undefined,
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

  // 筛选条件持久化
  useQueryPersist('credential', query);

  const defaultForm = () => ({
    name: '',
    type: 'git_token' as string,
    username: '',
    secret: '',
    remark: '',
    statusEnabled: true,
  });
  const form = reactive(defaultForm());

  // 编辑时密钥可不填（表示不修改）
  const secretRules = computed(() =>
    isEdit.value
      ? []
      : [{ required: true, message: t('credentialList.secretRequired') }]
  );

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageCredentials({ ...query });
      tableData.value = res.data?.list || [];
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const search = () => {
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

  const openEdit = (record: CredentialItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    Object.assign(form, {
      name: record.name,
      type: record.type,
      username: record.username || '',
      secret: '',
      remark: record.remark,
      statusEnabled: record.status === 1,
    });
    drawerVisible.value = true;
  };

  const onSave = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return;
    }
    saving.value = true;
    try {
      const data: CredentialSaveData = {
        id: editingId.value || undefined,
        name: form.name,
        type: form.type,
        username: form.username || undefined,
        secret: form.secret || undefined,
        remark: form.remark,
        status: form.statusEnabled ? 1 : 0,
      };
      await saveCredential(data);
      Message.success(t('credentialList.saveSuccess'));
      drawerVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  const onDelete = async (record: CredentialItem) => {
    try {
      await deleteCredential(record.id);
      Message.success(t('credentialList.deleteSuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  /** 删除前输入凭据名称二次确认（凭据删除影响依赖它的服务与服务器） */
  const onConfirmDelete = async (record: CredentialItem) => {
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content: t('credentialList.deleteConfirm'),
      keyword: record.name,
    });
    if (ok) {
      await onDelete(record);
    }
  };

  onMounted(() => {
    loadData();
  });
</script>

<style scoped lang="less">
  .credential-list {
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
