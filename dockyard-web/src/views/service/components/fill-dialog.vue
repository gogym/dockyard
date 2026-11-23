<template>
  <!-- 模板补全：把模板中空缺的必填项集中填一次，自动分发到相关步骤 -->
  <a-modal
    v-model:visible="fillVisible"
    :title="t('serviceList.templateFillTitle')"
    :width="580"
    :mask-closable="false"
    :ok-text="t('serviceList.templateFillOk')"
    :cancel-text="t('serviceList.templateFillLater')"
    @before-ok="applyFill"
  >
    <div class="fill-form">
      <div class="fill-hint">{{ t('serviceList.templateFillHint') }}</div>
      <a-alert v-if="needsDeployFiles" type="warning" class="fill-alert">
        {{ t('serviceList.templateDeployFilesNotice') }}
      </a-alert>
      <a-form layout="vertical" :model="fillDraft">
        <a-form-item
          v-if="needsToolchains"
          :label="t('serviceList.stepToolchains')"
        >
          <a-select
            v-model="fillToolchains"
            :placeholder="t('serviceList.stepToolchainsPlaceholder')"
            multiple
            allow-clear
          >
            <a-option
              v-for="item in hostToolchainOptions"
              :key="item.id"
              :value="item.id"
            >
              {{ item.name }}（{{
                t(
                  `toolchainList.type${item.type
                    .charAt(0)
                    .toUpperCase()}${item.type.slice(1)}`
                )
              }}）
            </a-option>
          </a-select>
          <template #extra>
            <span class="fill-scope">
              {{
                hostToolchainOptions.length
                  ? t('serviceList.stepToolchainsHint')
                  : t('serviceList.templateFillToolchainEmpty')
              }}
            </span>
          </template>
        </a-form-item>
        <a-form-item
          v-for="item in fillItems"
          :key="item.key"
          :label="t(item.labelKey)"
        >
          <a-input
            v-if="item.kind === 'text'"
            v-model="fillDraft[item.key]"
            :placeholder="item.placeholder"
            allow-clear
          />
          <a-textarea
            v-else-if="item.kind === 'textarea'"
            v-model="fillDraft[item.key]"
            :auto-size="{ minRows: 3, maxRows: 8 }"
            :placeholder="item.placeholder"
          />
          <a-select
            v-else
            v-model="fillDraft[item.key]"
            :placeholder="t('serviceList.stepCredentialPlaceholder')"
            allow-clear
          >
            <a-option
              v-for="cred in credentialOptions"
              :key="cred.name"
              :value="cred.name"
            >
              {{ cred.name }}（{{ cred.type }}）
            </a-option>
          </a-select>
          <template #extra>
            <span class="fill-scope">{{
              t('serviceList.templateFillScope', {
                steps: item.stepNames.join('、'),
              })
            }}</span>
          </template>
        </a-form-item>
      </a-form>
    </div>
  </a-modal>
</template>

<script setup lang="ts">
  import { computed, reactive, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import type { CredentialItem } from '@/api/credential';
  import type { ToolchainItem } from '@/api/toolchain';
  import type { PipelineStep } from '@/api/service';
  import type { Id } from '@/api/id';
  import { fillFieldsOf } from '../step-meta';
  import { filesOfStep } from '../composables/use-pipeline-steps';

  const { t } = useI18n();

  const props = defineProps<{
    /** 服务编排步骤列表（form.pipelineSteps 引用，补全结果实时写回） */
    steps: PipelineStep[];
    /** 宿主机步骤可用的工具链下拉 */
    hostToolchainOptions: ToolchainItem[];
    /** 凭据下拉（补全项为凭据类型时使用） */
    credentialOptions: CredentialItem[];
  }>();

  const emit = defineEmits<{ (e: 'sync-deploy-dir', value: string): void }>();

  /** 补全项：同一配置键在多个步骤间共享，填一次同步到所有相关步骤 */
  interface FillItem {
    key: string;
    labelKey: string;
    kind: 'text' | 'textarea' | 'credential';
    placeholder?: string;
    stepNames: string[];
  }

  const fillVisible = ref(false);
  const fillDraft = reactive<Record<string, string>>({});
  const fillToolchains = ref<Id[]>([]);

  const isBlank = (value: unknown) => !String(value ?? '').trim();

  /** 模板含“下发部署文件”但该步骤还没配置文件时，在补全弹窗里提醒一句 */
  const needsDeployFiles = computed(() =>
    props.steps.some(
      (step) => step.type === 'deploy_files' && filesOfStep(step).length === 0
    )
  );

  /** 宿主机构建但还没选工具链的步骤（多选值不适合放进文本草稿，单独维护） */
  const needsToolchains = computed(() =>
    props.steps.some(
      (step) =>
        step.type === 'docker_run' &&
        String(step.config.mode) === 'host' &&
        (!Array.isArray(step.config.toolchainIds) ||
          step.config.toolchainIds.length === 0)
    )
  );

  /** 待补全项：只列出至少有一个步骤还是空值的字段，全部已填则不打扰 */
  const fillItems = computed<FillItem[]>(() => {
    const map = new Map<string, FillItem>();
    props.steps.forEach((step) => {
      fillFieldsOf(step).forEach((field) => {
        const item = map.get(field.key) || {
          key: field.key,
          labelKey: field.labelKey,
          kind: field.kind,
          placeholder: field.placeholder,
          stepNames: [] as string[],
        };
        const stepName = step.name || t(`serviceList.stepType_${step.type}`);
        if (!item.stepNames.includes(stepName)) {
          item.stepNames.push(stepName);
        }
        item.placeholder = item.placeholder || field.placeholder;
        map.set(field.key, item);
      });
    });
    return [...map.values()].filter((item) =>
      props.steps.some(
        (step) =>
          fillFieldsOf(step).some((field) => field.key === item.key) &&
          isBlank(step.config[item.key])
      )
    );
  });

  /** 打开补全弹窗：用已有的非空值初始化草稿（共享字段已有值时不重复输入） */
  const open = () => {
    Object.keys(fillDraft).forEach((key) => {
      delete fillDraft[key];
    });
    const items = fillItems.value;
    items.forEach((item) => {
      const filled = props.steps
        .map((step) => step.config[item.key])
        .find((value) => !isBlank(value));
      if (filled !== undefined) {
        fillDraft[item.key] = String(filled);
      }
    });
    if (items.length === 0 && !needsToolchains.value) {
      Message.info(t('serviceList.templateFillNone'));
      return;
    }
    // 工具链：沿用已有步骤的选择，避免每个步骤重复选（只保留当前执行机器上的）
    const sharedIds = props.steps
      .filter(
        (step) =>
          step.type === 'docker_run' && String(step.config.mode) === 'host'
      )
      .map((step) =>
        Array.isArray(step.config.toolchainIds)
          ? (step.config.toolchainIds as Id[])
          : []
      )
      .find((ids) => ids.length > 0);
    // 步骤配置里的 toolchainIds 来自库中 JSON（可能是数字），下拉选项 ID 是雪花字符串，按字符串取交集
    const available = new Set(
      props.hostToolchainOptions.map((item) => String(item.id))
    );
    fillToolchains.value = sharedIds
      ? sharedIds.filter((id) => available.has(String(id)))
      : [];
    fillVisible.value = true;
  };

  /** 补全确认：只写回空值，不覆盖用户在步骤里单独调过的配置 */
  const applyFill = (): boolean => {
    const items = fillItems.value.slice();
    let filled = 0;
    items.forEach((item) => {
      const value = String(fillDraft[item.key] ?? '').trim();
      if (!value) {
        return;
      }
      filled += 1;
      props.steps.forEach((step) => {
        const applies = fillFieldsOf(step).some(
          (field) => field.key === item.key
        );
        if (applies && isBlank(step.config[item.key])) {
          step.config[item.key] = value;
        }
      });
    });
    fillVisible.value = false;
    // 工具链只写给“宿主机构建”且尚未选择的步骤
    if (fillToolchains.value.length > 0) {
      props.steps.forEach((step) => {
        if (step.type !== 'docker_run' || String(step.config.mode) !== 'host') {
          return;
        }
        const ids = Array.isArray(step.config.toolchainIds)
          ? step.config.toolchainIds
          : [];
        if (ids.length === 0) {
          step.config.toolchainIds = [...fillToolchains.value];
          filled += 1;
        }
      });
    }
    // 服务级部署目录为空时一并补上，避免不同步骤各自维护两份目录
    const deployDir = String(fillDraft.deployDir ?? '').trim();
    if (deployDir) {
      emit('sync-deploy-dir', deployDir);
    }
    if (filled > 0) {
      Message.success(t('serviceList.templateFillApplied', { count: filled }));
    } else {
      Message.info(t('serviceList.templateFillNone'));
    }
    return true;
  };

  defineExpose({ open });
</script>

<style scoped lang="less">
  // 模板补全弹窗
  .fill-form {
    .fill-hint {
      margin-bottom: 12px;
      color: var(--color-text-3);
      font-size: 12px;
      line-height: 1.6;
    }

    .fill-alert {
      margin-bottom: 12px;
    }

    .fill-scope {
      color: var(--color-text-3);
      font-size: 12px;
    }
  }
</style>
