<template>
  <div class="container">
    <a-card :bordered="false" class="general-card">
      <template #title>
        <div class="page-header">
          <span class="page-title">{{ t('accountToken.title') }}</span>
        </div>
      </template>
      <template #extra>
        <a-button type="primary" @click="openCreate">
          <template #icon><icon-plus /></template>
          {{ t('accountToken.create') }}
        </a-button>
      </template>
      <div class="page-desc">{{ t('accountToken.description') }}</div>

      <a-table
        :data="tokens"
        :loading="loading"
        :pagination="false"
        :bordered="{ cell: true }"
        row-key="id"
        size="medium"
      >
        <template #columns>
          <a-table-column
            :title="t('accountToken.colName')"
            data-index="name"
            :width="180"
            ellipsis
            tooltip
          />
          <a-table-column :title="t('accountToken.colPrefix')" :width="170">
            <template #cell="{ record }">
              <a-typography-text copyable
                >{{ record.tokenPrefix }}…</a-typography-text
              >
            </template>
          </a-table-column>
          <a-table-column :title="t('accountToken.colScope')" :width="260">
            <template #cell="{ record }">
              <template v-if="record.scope">
                <a-tag
                  v-for="item in scopeLabels(record.scope)"
                  :key="item"
                  size="small"
                  color="arcoblue"
                >
                  {{ item }}
                </a-tag>
              </template>
              <span v-else class="scope-none">{{
                t('accountToken.scopeNone')
              }}</span>
            </template>
          </a-table-column>
          <a-table-column :title="t('accountToken.colStatus')" :width="100">
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('accountToken.statusEnabled')"
                :label-off="t('accountToken.statusRevoked')"
              />
            </template>
          </a-table-column>
          <a-table-column :title="t('accountToken.colExpires')" :width="170">
            <template #cell="{ record }">
              {{ record.expiresAt || t('accountToken.never') }}
            </template>
          </a-table-column>
          <a-table-column :title="t('accountToken.colLastUsed')" :width="250">
            <template #cell="{ record }">
              <template v-if="record.lastUsedAt">
                {{ record.lastUsedAt }}
                <span v-if="record.lastUsedIp" class="last-ip"
                  >（{{ record.lastUsedIp }}）</span
                >
              </template>
              <span v-else>-</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('accountToken.createdAt')"
            data-index="createdAt"
            :width="170"
          />
          <a-table-column :title="t('common.operation')" :width="100">
            <template #cell="{ record }">
              <a-button
                v-if="record.status === 1"
                size="mini"
                status="danger"
                type="text"
                @click="onRevoke(record)"
              >
                {{ t('accountToken.revoke') }}
              </a-button>
            </template>
          </a-table-column>
        </template>
      </a-table>
      <EmptyState
        v-if="!loading && tokens.length === 0"
        :description="t('accountToken.empty')"
      />
    </a-card>

    <!-- 创建 Token -->
    <a-modal
      v-model:visible="createVisible"
      :title="t('accountToken.createTitle')"
      :on-before-ok="submitCreate"
      :ok-loading="submitting"
      :ok-text="t('layout.confirm')"
      :cancel-text="t('layout.cancel')"
      :width="480"
      unmount-on-close
    >
      <a-form :model="{}" layout="vertical">
        <a-form-item :label="t('accountToken.formName')" required>
          <a-input
            v-model="form.name"
            :max-length="64"
            :placeholder="t('accountToken.formNamePh')"
            allow-clear
          />
        </a-form-item>
        <a-form-item :label="t('accountToken.formScope')">
          <a-select
            v-model="form.scope"
            multiple
            :placeholder="t('accountToken.formScopePh')"
            allow-clear
          >
            <a-option
              v-for="opt in SCOPE_OPTIONS"
              :key="opt.value"
              :value="opt.value"
            >
              {{ t(opt.label) }}
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item :label="t('accountToken.formExpires')">
          <a-select v-model="form.expiresDays" allow-clear>
            <a-option :value="30">{{
              t('accountToken.expiresDays30')
            }}</a-option>
            <a-option :value="90">{{
              t('accountToken.expiresDays90')
            }}</a-option>
            <a-option :value="365">{{
              t('accountToken.expiresDays365')
            }}</a-option>
          </a-select>
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 明文仅展示一次 -->
    <a-modal
      v-model:visible="createdVisible"
      :title="t('accountToken.createdTitle')"
      :width="520"
      :hide-cancel="true"
      :ok-text="t('accountToken.createdOk')"
      unmount-on-close
    >
      <a-alert type="warning">{{ t('accountToken.createdHint') }}</a-alert>
      <div class="token-plain">
        <code class="token-plain-text">{{ createdToken }}</code>
        <a-button size="small" type="outline" @click="copyToken">
          <template #icon><icon-copy /></template>
          {{ t('accountToken.copy') }}
        </a-button>
      </div>
    </a-modal>
  </div>
</template>

<script lang="ts" setup>
  import { ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message, Modal } from '@arco-design/web-vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import StatusTag from '@/components/status-tag/index.vue';
  import {
    listApiTokens,
    createApiToken,
    revokeApiToken,
    type ApiTokenItem,
  } from '@/api/token';
  import { copyToClipboard } from '@/utils/clipboard';

  const { t } = useI18n();
  const loading = ref(false);
  const tokens = ref<ApiTokenItem[]>([]);

  // 授权范围选项（与后端权限目录对齐，仅暴露 OpenAPI 常用子集）
  const SCOPE_OPTIONS = [
    { value: 'deploy:view', label: 'accountToken.scopeDeployView' },
    { value: 'deploy:create', label: 'accountToken.scopeDeployCreate' },
    { value: 'deploy:cancel', label: 'accountToken.scopeDeployCancel' },
    { value: 'service:view', label: 'accountToken.scopeServiceView' },
    { value: 'server:view', label: 'accountToken.scopeServerView' },
  ];

  const scopeLabelMap: Record<string, string> = Object.fromEntries(
    SCOPE_OPTIONS.map((opt) => [opt.value, opt.label])
  );

  /** 授权范围转展示文案 */
  const scopeLabels = (scope: string) =>
    scope.split(',').map((code) => {
      const key = scopeLabelMap[code.trim()];
      return key ? t(key) : code.trim();
    });

  const load = async () => {
    loading.value = true;
    try {
      const { data } = await listApiTokens();
      tokens.value = data || [];
    } finally {
      loading.value = false;
    }
  };

  // ---------- 创建 ----------
  const createVisible = ref(false);
  const submitting = ref(false);
  const form = ref<{ name: string; scope: string[]; expiresDays?: number }>({
    name: '',
    scope: [],
  });

  const openCreate = () => {
    form.value = { name: '', scope: [] };
    createVisible.value = true;
  };

  const createdVisible = ref(false);
  const createdToken = ref('');

  /** 提交创建；失败返回 false 保持弹窗打开 */
  const submitCreate = async (): Promise<boolean> => {
    const name = form.value.name.trim();
    if (!name) {
      Message.warning(t('accountToken.formNameRequired'));
      return false;
    }
    submitting.value = true;
    try {
      const { data } = await createApiToken({
        name,
        scope: form.value.scope.join(','),
        expiresDays: form.value.expiresDays,
      });
      createdToken.value = data?.token || '';
      createVisible.value = false;
      createdVisible.value = true;
      await load();
      return true;
    } finally {
      submitting.value = false;
    }
  };

  const copyToken = async () => {
    try {
      await copyToClipboard(createdToken.value);
      Message.success(t('accountToken.copied'));
    } catch (e) {
      // 两条复制路径都不可用时，提示用户手动选取
      Message.warning(String(e));
    }
  };

  // ---------- 吊销 ----------
  const onRevoke = (record: ApiTokenItem) => {
    Modal.confirm({
      title: t('accountToken.revokeTitle'),
      content: t('accountToken.revokeContent', { name: record.name }),
      okButtonProps: { status: 'danger' },
      hideCancel: false,
      onOk: async () => {
        await revokeApiToken(record.id);
        Message.success(t('accountToken.revoked'));
        await load();
      },
    });
  };

  load();
</script>

<style scoped lang="less">
  .page-header {
    display: flex;
    align-items: center;
  }

  .page-title {
    font-weight: 500;
    font-size: 16px;
  }

  .page-desc {
    margin-bottom: 16px;
    color: var(--color-text-3);
    font-size: 13px;
    line-height: 1.6;
  }

  .scope-none {
    color: var(--color-text-3);
    font-size: 12px;
  }

  .last-ip {
    color: var(--color-text-3);
    font-size: 12px;
  }

  .token-plain {
    display: flex;
    gap: 8px;
    align-items: center;
    margin-top: 12px;
    padding: 10px 12px;
    background: var(--color-fill-2);
    border-radius: 4px;

    .token-plain-text {
      flex: 1;
      color: var(--color-text-1);
      font-size: 13px;
      word-break: break-all;
    }
  }
</style>
