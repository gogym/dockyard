<template>
  <!-- 模板库：内置场景模板 + 我的模板，套用后可一次补全必填信息 -->
  <a-modal v-model:visible="visible" :title="t('serviceList.templateLibraryTitle')" :width="820" :footer="false" unmount-on-close>
    <div class="template-picker">
      <div class="template-picker-hint">{{ t('serviceList.templateLibraryHint') }}</div>

      <a-radio-group v-if="steps.length > 0" v-model="applyMode" type="button" size="small">
        <a-radio value="replace">{{ t('serviceList.templateModeReplace') }}</a-radio>
        <a-radio value="append">{{ t('serviceList.templateModeAppend') }}</a-radio>
      </a-radio-group>

      <div class="template-picker-section">{{ t('serviceList.templateBuiltin') }}</div>
      <div class="template-picker-grid">
        <div v-for="tpl in STEP_TEMPLATES" :key="tpl.key" class="template-picker-card" @click="useTemplate(tpl)">
          <div class="template-card-head">
            <span class="template-card-name">{{ t(`serviceList.template_${tpl.key}`) }}</span>
            <a-tag size="small">{{ t('serviceList.templateStepCount', { count: tpl.steps.length }) }}</a-tag>
          </div>
          <div class="template-card-desc">{{ t(`serviceList.template_${tpl.key}Desc`) }}</div>
          <div class="template-card-flow">
            <template v-for="(item, i) in tpl.steps" :key="i">
              <span>{{ t(`serviceList.stepType_${item.type}`) }}</span>
              <span v-if="i < tpl.steps.length - 1" class="template-arrow">→</span>
            </template>
          </div>
        </div>
      </div>

      <div class="template-picker-section template-mine-head">
        {{ t('serviceList.templateMine') }}
        <span class="template-mine-actions">
          <a-input
            v-model="myTemplateName"
            size="mini"
            :placeholder="t('serviceList.templateNamePlaceholder')"
            style="width: 220px"
          />
          <a-button size="mini" type="outline" :disabled="steps.length === 0" @click="saveMyTemplate">
            {{ t('serviceList.templateSaveCurrent') }}
          </a-button>
        </span>
      </div>

      <div v-if="myTemplates.length === 0" class="template-mine-empty">{{ t('serviceList.templateMineEmpty') }}</div>
      <div v-else class="template-mine-list">
        <div v-for="item in myTemplates" :key="item.id" class="template-mine-row">
          <span class="template-mine-name">{{ item.name }}</span>
          <span class="template-mine-meta">
            {{ t('serviceList.templateStepCount', { count: item.steps.length }) }} · {{ item.savedAt }}
          </span>
          <a-space size="mini">
            <a-button size="mini" type="text" @click="useTemplate(item)">{{ t('serviceList.templateUse') }}</a-button>
            <a-popconfirm :content="t('serviceList.templateDeleteConfirm')" @ok="removeMyTemplate(item.id)">
              <a-button size="mini" type="text" status="danger">{{ t('serviceList.delete') }}</a-button>
            </a-popconfirm>
          </a-space>
        </div>
      </div>
    </div>
  </a-modal>
</template>

<script setup lang="ts">
  import { computed, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import type { PipelineStep } from '@/api/service';
  import { STEP_TEMPLATES, type StepTemplateDef } from '../step-meta';
  import {
    buildStepsFromTemplate,
    loadMyTemplates,
    persistMyTemplates,
    type MyTemplate,
  } from '../composables/use-pipeline-template';
  import { defaultConfig } from '../composables/use-pipeline-steps';

  const { t } = useI18n();

  const props = defineProps<{
    visible: boolean;
    /** 当前编排步骤（用于追加模式判断与“另存为我的模板”快照） */
    steps: PipelineStep[];
    /** 服务部署目录（模板步骤默认配置的兜底值） */
    deployDir: string;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'apply', payload: { steps: PipelineStep[]; mode: 'replace' | 'append' }): void;
  }>();

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  const applyMode = ref<'replace' | 'append'>('replace');
  const myTemplates = ref<MyTemplate[]>([]);
  const myTemplateName = ref('');

  /** 打开弹窗：重置为覆盖模式并刷新我的模板列表 */
  const open = () => {
    applyMode.value = 'replace';
    myTemplates.value = loadMyTemplates();
    visible.value = true;
  };

  /** 套用模板（内置或我的）：按覆盖/追加模式交由父组件写入编排，随后进入必填项补全 */
  const useTemplate = (tpl: StepTemplateDef | MyTemplate) => {
    let steps: PipelineStep[];
    if ('id' in tpl) {
      // 我的模板来自浏览器缓存，与默认配置合并一层，补全新版本才有的字段（如部署文件列表）
      steps = (JSON.parse(JSON.stringify(tpl.steps)) as PipelineStep[]).map((step) => ({
        ...step,
        config: { ...defaultConfig(step.type, { deployDir: props.deployDir }), ...step.config },
      }));
    } else {
      steps = buildStepsFromTemplate(tpl, t, { deployDir: props.deployDir });
    }
    visible.value = false;
    emit('apply', { steps, mode: applyMode.value });
  };

  /** 把当前编排存为我的模板（含名称与步骤配置，存浏览器本地） */
  const saveMyTemplate = () => {
    if (props.steps.length === 0) {
      Message.warning(t('serviceList.templateEmpty'));
      return;
    }
    const name =
      myTemplateName.value.trim() || `${t('serviceList.templateMineDefaultName')} ${myTemplates.value.length + 1}`;
    myTemplates.value.unshift({
      id: `${Date.now()}`,
      name,
      savedAt: new Date().toISOString().slice(0, 10),
      steps: JSON.parse(JSON.stringify(props.steps)),
    });
    persistMyTemplates(myTemplates.value);
    myTemplateName.value = '';
    Message.success(t('serviceList.templateSaved', { name }));
  };

  const removeMyTemplate = (id: string) => {
    myTemplates.value = myTemplates.value.filter((item) => item.id !== id);
    persistMyTemplates(myTemplates.value);
  };

  defineExpose({ open });
</script>

<style scoped lang="less">
  // 模板库弹窗：内置模板卡片 + 我的模板
  .template-picker {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .template-picker-hint {
    font-size: 12px;
    color: var(--color-text-3);
  }

  .template-picker-section {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-top: 4px;
    font-size: 13px;
    font-weight: 600;
    color: var(--color-text-2);
  }

  .template-picker-grid {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }

  .template-picker-card {
    padding: 10px 12px;
    border: 1px solid var(--color-border-2);
    border-radius: 6px;
    cursor: pointer;
    transition: border-color 0.15s;

    &:hover {
      border-color: rgb(var(--arcoblue-6));
      background-color: var(--color-fill-1);
    }
  }

  .template-card-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  .template-card-name {
    font-size: 13px;
    font-weight: 600;
    color: var(--color-text-1);
  }

  .template-card-desc {
    margin-top: 6px;
    font-size: 12px;
    line-height: 1.6;
    color: var(--color-text-3);
  }

  .template-card-flow {
    margin-top: 6px;
    font-size: 12px;
    line-height: 1.6;
    color: var(--color-text-2);

    .template-arrow {
      margin: 0 4px;
      color: var(--color-text-4);
    }
  }

  .template-mine-actions {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    font-weight: 400;
  }

  .template-mine-empty {
    padding: 12px;
    border: 1px dashed var(--color-border-2);
    border-radius: 6px;
    font-size: 12px;
    color: var(--color-text-3);
  }

  .template-mine-list {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .template-mine-row {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 8px 12px;
    border: 1px solid var(--color-border-2);
    border-radius: 6px;

    .template-mine-name {
      flex: 1;
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: 13px;
      color: var(--color-text-1);
    }

    .template-mine-meta {
      font-size: 12px;
      color: var(--color-text-3);
    }
  }
</style>
