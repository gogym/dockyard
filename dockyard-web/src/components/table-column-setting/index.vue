<template>
  <a-popover
    :content-style="{ padding: '8px 0' }"
    position="br"
    trigger="click"
    unmount-on-close
  >
    <template #content>
      <div class="col-setting">
        <div class="col-setting-head">
          <span class="col-setting-title">{{ title }}</span>
          <a-link class="col-setting-reset" @click="emit('reset')">{{ resetText }}</a-link>
        </div>
        <div class="col-setting-body">
          <div v-for="col in columns" :key="col.key" class="col-setting-row">
            <a-checkbox
              class="col-setting-item"
              :model-value="!hidden.includes(col.key)"
              @change="emit('toggle', col.key)"
            >
              {{ col.title }}
            </a-checkbox>
            <a-input-number
              v-if="col.width"
              class="col-setting-width"
              size="mini"
              :min="60"
              :max="800"
              :model-value="widths?.[col.key]"
              :placeholder="String(col.width)"
              hide-button
              allow-clear
              @change="(val: number | undefined) => emit('set-width', col.key, val || undefined)"
            />
          </div>
        </div>
        <div class="col-setting-density">
          <span class="col-setting-density-label">{{ t('tableColumn.density') }}</span>
          <a-radio-group
            size="mini"
            type="button"
            :model-value="size"
            @change="onDensityChange"
          >
            <a-radio value="mini">{{ t('tableColumn.densityMini') }}</a-radio>
            <a-radio value="small">{{ t('tableColumn.densitySmall') }}</a-radio>
            <a-radio value="medium">{{ t('tableColumn.densityMedium') }}</a-radio>
            <a-radio value="large">{{ t('tableColumn.densityLarge') }}</a-radio>
          </a-radio-group>
        </div>
      </div>
    </template>
    <a-button>
      <template #icon><icon-settings /></template>
      {{ buttonText }}
    </a-button>
  </a-popover>
</template>

<script setup lang="ts">
  import type { ColumnMeta } from '@/hooks/table-columns';
  import useTableDensity, { type TableDensity } from '@/hooks/table-density';
  import { useI18n } from 'vue-i18n';

  defineProps<{
    columns: ColumnMeta[];
    hidden: string[];
    title: string;
    buttonText: string;
    resetText: string;
    widths?: Record<string, number>;
  }>();

  const emit = defineEmits<{
    (e: 'toggle', key: string): void;
    (e: 'reset'): void;
    (e: 'set-width', key: string, width?: number): void;
  }>();

  const { t } = useI18n();
  const { size, setSize } = useTableDensity();

  const onDensityChange = (value: string | number | boolean) => {
    setSize(value as TableDensity);
  };
</script>

<style scoped lang="less">
  .col-setting {
    min-width: 180px;
    max-width: 260px;
  }
  .col-setting-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 0 12px 8px;
    border-bottom: 1px solid var(--color-border-2);
  }
  .col-setting-title {
    font-weight: 600;
    font-size: 13px;
  }
  .col-setting-reset {
    font-size: 12px;
  }
  .col-setting-body {
    display: flex;
    flex-direction: column;
    padding: 8px 12px;
    max-height: 320px;
    overflow-y: auto;
  }
  .col-setting-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 6px;
  }
  .col-setting-row:last-child {
    margin-bottom: 0;
  }
  .col-setting-item {
    flex: 1;
  }
  .col-setting-width {
    width: 64px;
    margin-left: 8px;
  }
  .col-setting-density {
    padding: 8px 12px 4px;
    border-top: 1px solid var(--color-border-2);
  }
  .col-setting-density-label {
    display: block;
    margin-bottom: 6px;
    font-weight: 600;
    font-size: 13px;
  }
</style>
