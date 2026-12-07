<template>
  <div class="step-editor">
    <div class="step-toolbar">
      <a-button size="mini" type="primary" @click="openTemplatePicker">
        {{ t('serviceList.templateLibrary') }}
      </a-button>
      <a-button size="mini" type="outline" @click="openSvcTpl">
        {{ t('serviceList.svcTplButton') }}
      </a-button>
      <a-button size="mini" type="outline" @click="exportTemplate">
        {{ t('serviceList.exportTemplate') }}
      </a-button>
      <a-button size="mini" type="outline" @click="triggerImportTemplate">
        {{ t('serviceList.importTemplate') }}
      </a-button>
      <input
        ref="importInput"
        type="file"
        accept=".json,application/json"
        class="hidden-file"
        @change="onImportTemplateFile"
      />
    </div>
    <div class="step-list">
      <div
        v-for="(step, idx) in steps"
        :key="idx"
        class="step-item"
        :class="{ active: idx === selectedIndex }"
        @click="selectStep(idx)"
      >
        <span class="step-order">{{ idx + 1 }}</span>
        <div class="step-main">
          <div class="step-title">
            <component :is="stepMetaOf(step.type)?.icon" class="step-icon" />
            <span class="step-name">{{
              step.name || t('serviceList.stepUnnamed')
            }}</span>
            <a-tag
              size="small"
              :color="STAGE_COLOR[stepMetaOf(step.type)?.stage || 'build']"
            >
              {{
                t(
                  `serviceList.stepStage_${
                    stepMetaOf(step.type)?.stage || 'build'
                  }`
                )
              }}
            </a-tag>
            <!-- 标记徽标：条件执行（悬停看表达式）/ 人工确认卡点 / 失败容忍 -->
            <a-tooltip v-if="step.condition" :content="step.condition">
              <a-tag size="small" color="orange" class="step-flag">
                {{ t('serviceList.stepFlagCondition') }}
              </a-tag>
            </a-tooltip>
            <a-tooltip
              v-if="step.manualConfirm"
              :content="t('serviceList.stepManualConfirmHint')"
            >
              <a-tag size="small" color="purple" class="step-flag">
                {{ t('serviceList.stepFlagManual') }}
              </a-tag>
            </a-tooltip>
            <a-tooltip
              v-if="step.continueOnError"
              :content="t('serviceList.stepContinueOnErrorHint')"
            >
              <a-tag size="small" color="gray" class="step-flag">
                {{ t('serviceList.stepFlagContinue') }}
              </a-tag>
            </a-tooltip>
          </div>
          <div class="step-sub">
            <a-tag
              size="small"
              :color="
                LOCATION_COLOR[stepMetaOf(step.type)?.location || 'local']
              "
            >
              {{
                t(
                  `serviceList.stepLoc_${
                    stepMetaOf(step.type)?.location || 'local'
                  }`
                )
              }}
            </a-tag>
            <span class="step-summary">{{
              stepSummaryOf(step) || t('serviceList.stepSummaryEmpty')
            }}</span>
          </div>
        </div>
        <span class="step-actions" @click.stop>
          <a-button
            size="mini"
            type="text"
            :disabled="idx === 0"
            @click="moveStep(idx, -1)"
          >
            <template #icon><icon-up /></template>
          </a-button>
          <a-button
            size="mini"
            type="text"
            :disabled="idx === steps.length - 1"
            @click="moveStep(idx, 1)"
          >
            <template #icon><icon-down /></template>
          </a-button>
          <a-button size="mini" type="text" @click="duplicateStep(idx)">
            <template #icon><icon-copy /></template>
          </a-button>
          <a-button
            size="mini"
            type="text"
            status="danger"
            @click="removeStep(idx)"
          >
            <template #icon><icon-delete /></template>
          </a-button>
        </span>
      </div>

      <!-- 空编排：提供模板一键生成 -->
      <div v-if="steps.length === 0" class="step-empty">
        <div class="step-empty-text">{{
          t('serviceList.pipelineStepsEmpty')
        }}</div>
        <div class="step-templates">
          <div
            v-for="tpl in STEP_TEMPLATES"
            :key="tpl.key"
            class="template-card"
            @click="applyTemplate(tpl)"
          >
            <div class="template-name">{{
              t(`serviceList.template_${tpl.key}`)
            }}</div>
            <div class="template-desc">{{
              t(`serviceList.template_${tpl.key}Desc`)
            }}</div>
            <div class="template-flow">
              <template v-for="(item, i) in tpl.steps" :key="i">
                <span class="template-step">{{
                  t(`serviceList.stepType_${item.type}`)
                }}</span>
                <span v-if="i < tpl.steps.length - 1" class="template-arrow"
                  >→</span
                >
              </template>
            </div>
          </div>
        </div>
      </div>

      <div class="step-add">
        <a-button type="outline" long @click="stepPickerVisible = true">
          <template #icon><icon-plus /></template>
          {{ t('serviceList.addStep') }}
        </a-button>
      </div>
    </div>

    <!-- 模板库：内置场景模板 + 我的模板，套用后可一次补全必填信息（组件化至 components/template-picker.vue） -->
    <TemplatePicker
      ref="templatePickerRef"
      v-model:visible="templatePickerVisible"
      :steps="steps"
      :deploy-dir="deployDir"
      @apply="onTemplateApply"
    />

    <!-- 服务模板：整套编排（步骤 + 变量组 + 部署目录/类型）的保存与套用 -->
    <ServiceTemplateModal
      ref="svcTplRef"
      v-model:visible="svcTplVisible"
      :steps="steps"
      :variables="variables"
      :deploy-dir="deployDir"
      :deploy-type="deployType"
      :service-type="serviceType"
      @apply="onSvcTplApply"
    />

    <!-- 模板补全：把模板中空缺的必填项集中填一次，自动分发到相关步骤（组件化至 components/fill-dialog.vue） -->
    <FillDialog
      ref="fillDialogRef"
      :steps="steps"
      :host-toolchain-options="hostToolchainOptions"
      :credential-options="credentials"
      @sync-deploy-dir="(value: string) => emit('sync-deploy-dir', value)"
    />

    <!-- 步骤选择面板：卡片式展示作用与执行位置 -->
    <a-modal
      v-model:visible="stepPickerVisible"
      :title="t('serviceList.stepPickerTitle')"
      :width="760"
      :footer="false"
      unmount-on-close
    >
      <div class="step-picker">
        <div class="step-picker-hint">{{
          t('serviceList.stepPickerHint')
        }}</div>
        <div
          v-for="stage in STEP_STAGES"
          :key="stage"
          class="step-picker-group"
        >
          <div class="step-picker-group-title">{{
            t(`serviceList.stepStage_${stage}`)
          }}</div>
          <div class="step-picker-grid">
            <div
              v-for="meta in stepsOfStage(stage)"
              :key="meta.type"
              class="step-picker-card"
              @click="pickStep(meta.type)"
            >
              <div class="picker-card-head">
                <component :is="meta.icon" class="picker-card-icon" />
                <span class="picker-card-name">{{
                  t(`serviceList.stepType_${meta.type}`)
                }}</span>
                <a-tag size="small" :color="LOCATION_COLOR[meta.location]">
                  {{ t(`serviceList.stepLoc_${meta.location}`) }}
                </a-tag>
              </div>
              <div class="picker-card-desc">{{
                t(`serviceList.stepDesc_${meta.type}`)
              }}</div>
            </div>
          </div>
        </div>
      </div>
    </a-modal>

    <!-- 步骤配置弹窗：点击步骤或添加步骤后弹出（组件化至 components/step-config-modal.vue，部署文件内容编辑内嵌其中） -->
    <StepConfigModal
      v-model:visible="stepModalVisible"
      :step="currentStep"
      :steps="steps"
      :step-index="selectedIndex"
      :credential-options="credentials"
      :host-toolchain-options="hostToolchainOptions"
      :toolchain-scope-machine="toolchainScopeMachine"
      :toolchain-machine-missing="toolchainMachineMissing"
    />
  </div>
</template>

<script setup lang="ts">
  import { computed, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import { STEP_TYPES, type PipelineStep, type StepType } from '@/api/service';
  import type { CredentialItem } from '@/api/credential';
  import type { ToolchainItem } from '@/api/toolchain';
  import TemplatePicker from './template-picker.vue';
  import ServiceTemplateModal from './service-template-modal.vue';
  import FillDialog from './fill-dialog.vue';
  import StepConfigModal from './step-config-modal.vue';
  import type { ServiceTemplate } from '../composables/use-service-templates';
  import {
    defaultConfig,
    normalizeSteps,
    toEditSteps,
  } from '../composables/use-pipeline-steps';
  import {
    buildStepName,
    buildStepsFromTemplate,
    ensureUniqueStepNames,
  } from '../composables/use-pipeline-template';
  import {
    STEP_STAGES,
    STAGE_COLOR,
    LOCATION_COLOR,
    STEP_TEMPLATES,
    stepMetaOf,
    stepsOfStage,
    stepSummaryParts,
    type StepTemplateDef,
  } from '../step-meta';

  const props = defineProps<{
    /** 当前编排：数组结构只读（增删改一律 emit update:steps），步骤对象内部配置由配置弹窗就地编辑 */
    steps: PipelineStep[];
    /** 选中步骤下标：归属父表单（保存校验失败要定位到出错步骤），本组件只读写不回传副本 */
    selectedIndex: number;
    /** 服务级部署目录：新增步骤时作为步骤目录的兜底值 */
    deployDir: string;
    /** 导出流水线模板时的文件名前缀 */
    serviceName: string;
    /** 以下三项仅用于服务模板弹窗的快照回显 */
    variables: { key: string; value: string }[];
    deployType: string;
    serviceType: string;
    credentials: CredentialItem[];
    hostToolchainOptions: ToolchainItem[];
    toolchainScopeMachine: string;
    toolchainMachineMissing: boolean;
  }>();

  const emit = defineEmits<{
    (e: 'update:steps', steps: PipelineStep[]): void;
    (e: 'update:selectedIndex', index: number): void;
    /** 补全弹窗回填服务级部署目录（仅在为空时由父组件写入） */
    (e: 'sync-deploy-dir', value: string): void;
    /** 套用服务模板带的服务级字段：变量组/部署目录/部署类型/服务类型 */
    (
      e: 'service-template-applied',
      meta: Omit<ServiceTemplate, 'id' | 'name' | 'savedAt' | 'steps'>
    ): void;
  }>();

  const { t } = useI18n();

  const stepModalVisible = ref(false);
  const stepPickerVisible = ref(false);
  const templatePickerVisible = ref(false);
  const svcTplVisible = ref(false);

  const selectedIndex = computed({
    get: () => props.selectedIndex,
    set: (value: number) => emit('update:selectedIndex', value),
  });

  const currentStep = computed(() =>
    selectedIndex.value >= 0 && selectedIndex.value < props.steps.length
      ? props.steps[selectedIndex.value]
      : null
  );

  // ==================== 步骤编排 ====================

  const selectStep = (idx: number) => {
    selectedIndex.value = idx;
    stepModalVisible.value = true;
  };

  const addStep = (type: StepType) => {
    if (!type) {
      return;
    }
    const next = [
      ...props.steps,
      {
        type,
        name: buildStepName(type, new Set(props.steps.map((s) => s.name)), t),
        // 新增步骤的默认配置（健康检查超时/部署目录兑底等，见 composables/use-pipeline-steps.ts）
        config: defaultConfig(type, { deployDir: props.deployDir }),
      },
    ];
    emit('update:steps', next);
    selectedIndex.value = next.length - 1;
    stepModalVisible.value = true;
  };

  /** 步骤配置摘要：关键参数用 · 连接，不点开配置也能读懂这一步做什么 */
  const stepSummaryOf = (step: PipelineStep): string =>
    stepSummaryParts(step)
      .map((part) =>
        part.key ? t(part.key, part.named || {}) : part.text || ''
      )
      .filter(Boolean)
      .join(' · ');

  /** 选择面板选中类型：追加步骤后直接打开配置弹窗 */
  const pickStep = (type: StepType) => {
    stepPickerVisible.value = false;
    addStep(type);
  };

  const moveStep = (idx: number, offset: number) => {
    const target = idx + offset;
    if (target < 0 || target >= props.steps.length) {
      return;
    }
    const next = [...props.steps];
    [next[idx], next[target]] = [next[target], next[idx]];
    emit('update:steps', next);
    selectedIndex.value = target;
  };

  const removeStep = (idx: number) => {
    const next = props.steps.filter((_, i) => i !== idx);
    emit('update:steps', next);
    if (selectedIndex.value >= next.length) {
      selectedIndex.value = next.length - 1;
    }
  };

  /** 复制步骤：插入到原步骤之后，名称自动去重，配置深拷贝，随后弹窗供改名与调参 */
  const duplicateStep = (idx: number) => {
    const source = props.steps[idx];
    if (!source) {
      return;
    }
    const base = source.name || t(`serviceList.stepType_${source.type}`);
    const names = new Set(props.steps.map((s) => s.name));
    let name = `${base} copy`;
    let seq = 2;
    while (names.has(name)) {
      name = `${base} copy ${seq++}`;
    }
    const next = [...props.steps];
    next.splice(idx + 1, 0, {
      type: source.type,
      name,
      config: JSON.parse(JSON.stringify(source.config)),
      condition: source.condition,
      continueOnError: source.continueOnError,
      manualConfirm: source.manualConfirm,
    });
    emit('update:steps', next);
    // 副本默认就是要改的那一份：直接选中并打开配置弹窗，改名与改条件一次完成
    selectedIndex.value = idx + 1;
    stepModalVisible.value = true;
  };

  // ==================== 模板库 / 我的模板 / 必填项补全 ====================
  // 模板选择/另存与必填项补全已组件化至 components/template-picker.vue 与 components/fill-dialog.vue；
  // 我的模板存储、步骤实例化与名称去重移至 composables/use-pipeline-template.ts

  const templatePickerRef = ref<InstanceType<typeof TemplatePicker>>();
  const fillDialogRef = ref<InstanceType<typeof FillDialog>>();
  const svcTplRef = ref<InstanceType<typeof ServiceTemplateModal>>();

  const openTemplatePicker = () => {
    templatePickerRef.value?.open();
  };

  const openSvcTpl = () => {
    svcTplRef.value?.open();
  };

  /** 套用模板（内置或我的）：按覆盖/追加模式写入编排，然后进入必填项补全 */
  const onTemplateApply = ({
    steps,
    mode,
  }: {
    steps: PipelineStep[];
    mode: 'replace' | 'append';
  }) => {
    let next = steps;
    if (mode === 'append' && props.steps.length > 0) {
      next = [...props.steps, ...steps];
      ensureUniqueStepNames(next, t);
    }
    emit('update:steps', next);
    selectedIndex.value = 0;
    Message.success(t('serviceList.templateApplied', { count: steps.length }));
    fillDialogRef.value?.open();
  };

  /** 空编排时的模板卡片：直接生成整套步骤并进入必填项补全 */
  const applyTemplate = (tpl: StepTemplateDef) => {
    const next = buildStepsFromTemplate(tpl, t, { deployDir: props.deployDir });
    emit('update:steps', next);
    selectedIndex.value = 0;
    Message.success(t('serviceList.templateApplied', { count: next.length }));
    fillDialogRef.value?.open();
  };

  /** 套用服务模板：步骤合并默认配置后写回编排，服务级字段交由父表单落位 */
  const onSvcTplApply = (
    payload: Omit<ServiceTemplate, 'id' | 'name' | 'savedAt'>
  ) => {
    const { steps, ...meta } = payload;
    emit('service-template-applied', meta);
    emit(
      'update:steps',
      steps.map((step) => ({
        ...step,
        config: {
          ...defaultConfig(step.type, { deployDir: payload.deployDir }),
          ...step.config,
        },
      }))
    );
    selectedIndex.value = 0;
    Message.success(t('serviceList.templateApplied', { count: steps.length }));
    fillDialogRef.value?.open();
  };

  // ==================== 流水线模板导入导出 ====================

  const importInput = ref<HTMLInputElement>();

  /** 导出当前流水线为 JSON 模板（仅步骤，不含变量组与凭据明文） */
  const exportTemplate = () => {
    const steps = normalizeSteps(props.steps);
    if (!steps.length) {
      Message.warning(t('serviceList.templateEmpty'));
      return;
    }
    const payload = { name: props.serviceName || 'pipeline', steps };
    const blob = new Blob([JSON.stringify(payload, null, 2)], {
      type: 'application/json',
    });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `${props.serviceName || 'pipeline'}-pipeline.json`;
    link.click();
    URL.revokeObjectURL(url);
    Message.success(t('serviceList.templateExported'));
  };

  const triggerImportTemplate = () => importInput.value?.click();

  /** 导入模板：兼容 {name, steps} 与裸数组两种格式，整体替换当前步骤 */
  const onImportTemplateFile = async (event: Event) => {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    try {
      const parsed = JSON.parse(await file.text());
      const steps = Array.isArray(parsed) ? parsed : parsed?.steps;
      if (!Array.isArray(steps) || !steps.length) {
        Message.error(t('serviceList.templateInvalid'));
        return;
      }
      const valid = steps.every((step) =>
        STEP_TYPES.includes(step?.type as StepType)
      );
      if (!valid) {
        Message.error(t('serviceList.templateInvalid'));
        return;
      }
      emit('update:steps', toEditSteps(steps as PipelineStep[]));
      selectedIndex.value = -1;
      Message.success(t('serviceList.templateImported'));
    } catch {
      Message.error(t('serviceList.templateInvalid'));
    }
  };
</script>

<style scoped lang="less">
  // 本组件渲染在服务抽屉内（抽屉内容 teleport 到 body），样式放在顶层
  .step-editor {
    width: 100%;

    .step-toolbar {
      display: flex;
      gap: 8px;
      justify-content: flex-end;
      margin-bottom: 8px;
    }

    .hidden-file {
      display: none;
    }

    .step-list {
      margin-bottom: 12px;
      padding: 8px;
      background-color: var(--color-fill-1);
      border: 1px solid var(--color-border-2);
      border-radius: 4px;
    }

    .step-add {
      margin-top: 8px;
    }

    .step-item {
      display: flex;
      gap: 8px;
      align-items: flex-start;
      padding: 8px;
      border: 1px dashed transparent;
      border-radius: 4px;
      cursor: pointer;

      &:hover {
        background-color: var(--color-fill-2);
      }

      &.active {
        background-color: var(--color-fill-2);
        border-color: rgb(var(--arcoblue-6));
      }

      .step-order {
        display: inline-flex;
        flex-shrink: 0;
        align-items: center;
        justify-content: center;
        width: 20px;
        height: 20px;
        margin-top: 1px;
        color: #fff;
        font-size: 12px;
        background-color: rgb(var(--arcoblue-6));
        border-radius: 50%;
      }

      .step-main {
        display: flex;
        flex: 1;
        flex-direction: column;
        gap: 4px;
        min-width: 0;
      }

      .step-title {
        display: flex;
        gap: 6px;
        align-items: center;
        min-width: 0;

        :deep(.arco-tag) {
          flex-shrink: 0;
        }
      }

      .step-icon {
        flex-shrink: 0;
        color: var(--color-text-3);
      }

      .step-name {
        min-width: 0;
        overflow: hidden;
        font-weight: 500;
        white-space: nowrap;
        text-overflow: ellipsis;
      }

      .step-sub {
        display: flex;
        gap: 6px;
        align-items: center;
        min-width: 0;

        :deep(.arco-tag) {
          flex-shrink: 0;
        }
      }

      .step-summary {
        flex: 1;
        min-width: 0;
        overflow: hidden;
        color: var(--color-text-3);
        font-size: 12px;
        white-space: nowrap;
        text-overflow: ellipsis;
      }

      .step-actions {
        display: inline-flex;
        flex-shrink: 0;
        align-items: center;
      }
    }

    .step-empty {
      padding: 12px 0 4px;
      color: var(--color-text-3);
      font-size: 13px;
      text-align: center;
    }

    // 空编排时的模板卡片：一键生成整套步骤
    .step-templates {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 8px;
      margin-top: 12px;
      text-align: left;
    }

    .template-card {
      display: flex;
      flex-direction: column;
      gap: 4px;
      min-width: 0;
      padding: 10px 12px;
      background-color: var(--color-bg-2);
      border: 1px solid var(--color-border-2);
      border-radius: 6px;
      cursor: pointer;
      transition: border-color 0.15s;

      &:hover {
        border-color: rgb(var(--arcoblue-6));
      }

      .template-name {
        color: var(--color-text-1);
        font-weight: 500;
        font-size: 13px;
      }

      .template-desc {
        color: var(--color-text-3);
        font-size: 12px;
        line-height: 1.5;
      }

      .template-flow {
        color: var(--color-text-2);
        font-size: 12px;
        line-height: 1.6;
      }

      .template-arrow {
        margin: 0 4px;
        color: var(--color-text-4);
      }
    }
  }

  // 步骤选择面板：按阶段分组，卡片展示作用说明与执行位置
  .step-picker {
    display: flex;
    flex-direction: column;
    gap: 16px;
  }

  .step-picker-hint {
    margin-bottom: -8px;
    color: var(--color-text-3);
    font-size: 12px;
  }

  .step-picker-group-title {
    margin-bottom: 8px;
    color: var(--color-text-2);
    font-weight: 600;
    font-size: 13px;

    &::before {
      display: inline-block;
      width: 3px;
      height: 12px;
      margin-right: 6px;
      vertical-align: -1px;
      background-color: rgb(var(--arcoblue-6));
      border-radius: 2px;
      content: '';
    }
  }

  .step-picker-grid {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }

  .step-picker-card {
    padding: 10px 12px;
    border: 1px solid var(--color-border-2);
    border-radius: 6px;
    cursor: pointer;
    transition: border-color 0.15s;

    &:hover {
      background-color: var(--color-fill-1);
      border-color: rgb(var(--arcoblue-6));
    }

    .picker-card-head {
      display: flex;
      gap: 8px;
      align-items: center;
    }

    .picker-card-icon {
      flex-shrink: 0;
      color: rgb(var(--arcoblue-6));
    }

    .picker-card-name {
      color: var(--color-text-1);
      font-weight: 500;
      font-size: 13px;
    }

    :deep(.arco-tag) {
      margin-left: auto;
    }

    .picker-card-desc {
      margin-top: 6px;
      color: var(--color-text-3);
      font-size: 12px;
      line-height: 1.6;
    }
  }
</style>
