<template>
  <div class="config-page">
    <a-card :title="t('config.exportTitle')" class="block">
      <a-alert type="info">{{ t('config.exportDesc') }}</a-alert>
      <div class="actions">
        <a-button
          v-permission="['config:export']"
          type="primary"
          :loading="exporting"
          @click="onExport"
        >
          {{ t('config.exportBtn') }}
        </a-button>
      </div>
    </a-card>

    <a-card
      v-if="has(['config:import'])"
      :title="t('config.importTitle')"
      class="block"
    >
      <a-alert type="warning">{{ t('config.importDesc') }}</a-alert>

      <a-form :model="importForm" layout="vertical" class="import-form">
        <a-form-item :label="t('config.file')">
          <a-space>
            <input
              ref="fileInputRef"
              type="file"
              accept=".json,application/json"
              class="file-input"
              @change="onFilePick"
            />
            <a-button @click="pickFile">{{ t('config.chooseFile') }}</a-button>
            <span v-if="bundle" class="file-name">{{ fileName }}</span>
          </a-space>
        </a-form-item>

        <a-form-item :label="t('config.conflictStrategy')">
          <a-radio-group v-model="importForm.conflictStrategy" type="button">
            <a-radio value="skip">{{ t('config.strategySkip') }}</a-radio>
            <a-radio value="overwrite">{{
              t('config.strategyOverwrite')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>

        <a-form-item>
          <a-space>
            <a-button
              :disabled="!bundle"
              :loading="previewing"
              @click="onPreview"
            >
              {{ t('config.previewBtn') }}
            </a-button>
            <a-button
              v-permission="['config:import']"
              type="primary"
              :disabled="!bundle"
              :loading="importing"
              @click="onImport"
            >
              {{ t('config.importBtn') }}
            </a-button>
          </a-space>
        </a-form-item>
      </a-form>

      <template v-if="previewResult">
        <a-divider orientation="left">
          {{
            previewResult.dryRun
              ? t('config.previewResult')
              : t('config.importResult')
          }}
        </a-divider>
        <a-table
          :data="statRows"
          :columns="statColumns"
          :pagination="false"
          size="small"
          row-key="type"
        />
        <a-alert
          v-for="(warn, idx) in previewResult.warnings"
          :key="idx"
          type="warning"
          class="warn"
        >
          {{ warn }}
        </a-alert>
      </template>
    </a-card>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message, Modal } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import usePermission from '@/hooks/permission';
  import {
    exportConfig,
    importConfig,
    type ConfigBundle,
    type ConfigImportResult,
  } from '@/api/config';

  const { t } = useI18n();
  const { has } = usePermission();

  const exporting = ref(false);
  const previewing = ref(false);
  const importing = ref(false);

  const fileInputRef = ref<HTMLInputElement>();
  const bundle = ref<ConfigBundle | null>(null);
  const fileName = ref('');
  const importForm = reactive({
    conflictStrategy: 'skip' as 'skip' | 'overwrite',
  });
  const previewResult = ref<ConfigImportResult | null>(null);

  const statColumns = computed(() => [
    { title: t('config.statType'), dataIndex: 'label' },
    { title: t('config.statCreated'), dataIndex: 'created' },
    { title: t('config.statUpdated'), dataIndex: 'updated' },
    { title: t('config.statSkipped'), dataIndex: 'skipped' },
  ]);

  const statRows = computed(() => {
    const result = previewResult.value;
    if (!result) {
      return [];
    }
    return [
      { type: 'servers', label: t('config.statServers'), ...result.servers },
      { type: 'services', label: t('config.statServices'), ...result.services },
      {
        type: 'toolchains',
        label: t('config.statToolchains'),
        ...result.toolchains,
      },
      {
        type: 'credentials',
        label: t('config.statCredentials'),
        ...result.credentials,
      },
    ];
  });

  const pickFile = () => {
    fileInputRef.value?.click();
  };

  const isValidBundle = (value: unknown): value is ConfigBundle => {
    if (!value || typeof value !== 'object') {
      return false;
    }
    const candidate = value as Partial<ConfigBundle>;
    return !!(
      candidate.servers ||
      candidate.services ||
      candidate.toolchains ||
      candidate.credentials
    );
  };

  const onFilePick = async (event: Event) => {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) {
      return;
    }
    try {
      const text = await file.text();
      const parsed = JSON.parse(text);
      if (!isValidBundle(parsed)) {
        Message.error(t('config.fileInvalid'));
        return;
      }
      bundle.value = parsed;
      fileName.value = file.name;
      previewResult.value = null;
      Message.success(t('config.fileLoaded'));
    } catch {
      Message.error(t('config.fileInvalid'));
    } finally {
      // 允许重复选择同一文件
      input.value = '';
    }
  };

  const downloadBundle = (data: ConfigBundle) => {
    const blob = new Blob([JSON.stringify(data, null, 2)], {
      type: 'application/json',
    });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = `dockyard-config-${dayjs().format(
      'YYYYMMDD-HHmmss'
    )}.json`;
    anchor.click();
    URL.revokeObjectURL(url);
  };

  const onExport = async () => {
    exporting.value = true;
    try {
      const res = await exportConfig();
      if (!res.data) {
        Message.error(t('config.exportEmpty'));
        return;
      }
      downloadBundle(res.data);
      Message.success(t('config.exportSuccess'));
    } catch {
      // 请求层已统一提示
    } finally {
      exporting.value = false;
    }
  };

  const onPreview = async () => {
    if (!bundle.value) {
      Message.warning(t('config.noFile'));
      return;
    }
    previewing.value = true;
    try {
      const res = await importConfig({
        bundle: bundle.value,
        conflictStrategy: importForm.conflictStrategy,
        dryRun: true,
      });
      previewResult.value = res.data || null;
    } catch {
      // 请求层已统一提示
    } finally {
      previewing.value = false;
    }
  };

  const doImport = async () => {
    if (!bundle.value) {
      return;
    }
    importing.value = true;
    try {
      const res = await importConfig({
        bundle: bundle.value,
        conflictStrategy: importForm.conflictStrategy,
        dryRun: false,
      });
      previewResult.value = res.data || null;
      Message.success(t('config.importSuccess'));
    } catch {
      // 请求层已统一提示
    } finally {
      importing.value = false;
    }
  };

  const onImport = () => {
    if (!bundle.value) {
      Message.warning(t('config.noFile'));
      return;
    }
    Modal.confirm({
      title: t('config.importConfirmTitle'),
      content: t('config.importConfirmContent'),
      onOk: doImport,
    });
  };
</script>

<style scoped lang="less">
  .config-page {
    padding: 16px;

    .block {
      margin-bottom: 16px;
    }

    .actions {
      margin-top: 12px;
    }

    .import-form {
      max-width: 680px;
      margin-top: 12px;
    }

    .file-input {
      display: none;
    }

    .file-name {
      color: var(--color-text-2);
      font-size: 13px;
    }

    .warn {
      margin-top: 8px;
    }
  }
</style>
