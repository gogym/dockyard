<template>
  <!-- 服务模板：整套编排快照（步骤 + 变量组 + 部署目录/类型）的保存与套用 -->
  <a-modal v-model:visible="visible" :title="t('serviceList.svcTplTitle')" :width="680" :footer="false" unmount-on-close>
    <div class="svc-template">
      <div class="svc-template-hint">{{ t('serviceList.svcTplHint') }}</div>

      <div class="svc-template-section">
        {{ t('serviceList.svcTplSaveSection') }}
        <span class="svc-template-actions">
          <a-input
            v-model="templateName"
            size="mini"
            :placeholder="t('serviceList.svcTplNamePlaceholder')"
            style="width: 220px"
          />
          <a-button size="mini" type="outline" :disabled="steps.length === 0" @click="saveTemplate">
            {{ t('serviceList.svcTplSaveCurrent') }}
          </a-button>
        </span>
      </div>

      <div v-if="templates.length === 0" class="svc-template-empty">{{ t('serviceList.svcTplEmpty') }}</div>
      <div v-else class="svc-template-list">
        <div v-for="item in templates" :key="item.id" class="svc-template-row">
          <span class="svc-template-name">{{ item.name }}</span>
          <span class="svc-template-meta">
            {{ t('serviceList.templateStepCount', { count: item.steps.length }) }}
            <template v-if="item.variables.length">
              · {{ t('serviceList.svcTplVarCount', { count: item.variables.length }) }}
            </template>
            · {{ item.savedAt }}
          </span>
          <a-space size="mini">
            <a-button size="mini" type="text" @click="useTemplate(item)">{{ t('serviceList.templateUse') }}</a-button>
            <a-popconfirm :content="t('serviceList.templateDeleteConfirm')" @ok="removeTemplate(item.id)">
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
  import {
    loadServiceTemplates,
    persistServiceTemplates,
    type ServiceTemplate,
  } from '../composables/use-service-templates';

  const { t } = useI18n();

  const props = defineProps<{
    visible: boolean;
    /** 当前编排步骤（保存模板时快照） */
    steps: PipelineStep[];
    /** 当前变量组 */
    variables: { key: string; value: string }[];
    /** 服务级部署目录/类型（随模板一并保存） */
    deployDir: string;
    deployType: string;
    serviceType: string;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'apply', payload: Omit<ServiceTemplate, 'id' | 'name' | 'savedAt'>): void;
  }>();

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  const templates = ref<ServiceTemplate[]>([]);
  const templateName = ref('');

  /** 打开弹窗：刷新模板列表 */
  const open = () => {
    templates.value = loadServiceTemplates();
    visible.value = true;
  };

  /** 把当前整套编排存为服务模板（深拷贝快照，存浏览器本地） */
  const saveTemplate = () => {
    if (props.steps.length === 0) {
      Message.warning(t('serviceList.templateEmpty'));
      return;
    }
    const name =
      templateName.value.trim() || `${t('serviceList.svcTplDefaultName')} ${templates.value.length + 1}`;
    templates.value.unshift({
      id: `${Date.now()}`,
      name,
      savedAt: new Date().toISOString().slice(0, 10),
      steps: JSON.parse(JSON.stringify(props.steps)) as PipelineStep[],
      variables: JSON.parse(JSON.stringify(props.variables)) as { key: string; value: string }[],
      deployDir: props.deployDir,
      deployType: props.deployType,
      serviceType: props.serviceType,
    });
    persistServiceTemplates(templates.value);
    templateName.value = '';
    Message.success(t('serviceList.templateSaved', { name }));
  };

  /** 套用模板：整套写回表单（覆盖当前编排），由父组件合并默认配置并进入必填项补全 */
  const useTemplate = (item: ServiceTemplate) => {
    visible.value = false;
    emit('apply', {
      steps: JSON.parse(JSON.stringify(item.steps)) as PipelineStep[],
      variables: JSON.parse(JSON.stringify(item.variables || [])) as { key: string; value: string }[],
      deployDir: item.deployDir || '',
      deployType: item.deployType || 'docker_compose',
      serviceType: item.serviceType || 'backend',
    });
  };

  const removeTemplate = (id: string) => {
    templates.value = templates.value.filter((item) => item.id !== id);
    persistServiceTemplates(templates.value);
  };

  defineExpose({ open });
</script>

<style scoped lang="less">
  .svc-template {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .svc-template-hint {
    font-size: 12px;
    color: var(--color-text-3);
  }

  .svc-template-section {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-size: 13px;
    font-weight: 600;
    color: var(--color-text-2);
  }

  .svc-template-actions {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    font-weight: 400;
  }

  .svc-template-empty {
    padding: 12px;
    border: 1px dashed var(--color-border-2);
    border-radius: 6px;
    font-size: 12px;
    color: var(--color-text-3);
  }

  .svc-template-list {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .svc-template-row {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 8px 12px;
    border: 1px solid var(--color-border-2);
    border-radius: 6px;

    .svc-template-name {
      flex: 1;
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: 13px;
      color: var(--color-text-1);
    }

    .svc-template-meta {
      flex-shrink: 0;
      font-size: 12px;
      color: var(--color-text-3);
    }
  }
</style>
