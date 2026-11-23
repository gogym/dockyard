<template>
  <!-- 任务详情抽屉：任务全量信息 + 步骤执行明细（列表默认隐藏的低频列在此查看） -->
  <a-drawer
    v-model:visible="visible"
    :title="t('deployList.detailTitle')"
    :width="720"
    unmount-on-close
  >
    <a-spin :loading="loading" style="width: 100%">
      <template v-if="task">
        <a-alert v-if="task.errorMsg" type="error" class="detail-error">{{
          task.errorMsg
        }}</a-alert>

        <div class="detail-section-title">{{
          t('deployList.detailBasicTitle')
        }}</div>
        <a-descriptions :column="2" size="small" bordered class="detail-desc">
          <a-descriptions-item :label="t('deployList.detailTaskId')"
            >#{{ task.id }}</a-descriptions-item
          >
          <a-descriptions-item :label="t('deployList.colStatus')">
            <StatusTag kind="task" :value="task.status" />
          </a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colService')">{{
            task.serviceName
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colServer')">{{
            task.serverName
          }}</a-descriptions-item>
          <a-descriptions-item
            v-if="task.envName"
            :label="t('deployList.colEnv')"
            >{{ task.envName }}</a-descriptions-item
          >
          <a-descriptions-item :label="t('deployList.colAction')">
            <StatusTag kind="action" :value="task.action" />
          </a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colTag')">{{
            task.deployTag || '-'
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colProfile')">{{
            task.profile || '-'
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.jvmOpts')" :span="2">
            {{ task.jvmOpts || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colTriggerType')">
            <StatusTag kind="trigger" :value="task.triggerType" />
          </a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colTriggerBy')">{{
            task.triggerBy || '-'
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colCost')">{{
            formatCost(task.costMs)
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.colCreatedAt')">{{
            task.createdAt || '-'
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.beginTime')">{{
            task.startTime || '-'
          }}</a-descriptions-item>
          <a-descriptions-item :label="t('deployList.endTime')">{{
            task.endTime || '-'
          }}</a-descriptions-item>
          <a-descriptions-item
            v-if="task.retryFromTaskId"
            :span="2"
            :label="t('deployList.detailRetryFrom')"
          >
            #{{ task.retryFromTaskId }}
          </a-descriptions-item>
        </a-descriptions>

        <div class="detail-section-title">
          {{ t('deployList.detailStepsTitle') }}
          <span v-if="steps.length" class="detail-steps-summary">
            {{
              t('deployList.stepSummary', {
                done: doneStepCount,
                total: steps.length,
              })
            }}
          </span>
        </div>
        <a-table :data="steps" :pagination="false" size="small">
          <template #columns>
            <a-table-column :title="'#'" :width="50" align="center">
              <template #cell="{ record }">{{ record.stepNo }}</template>
            </a-table-column>
            <a-table-column
              :title="t('deployList.stepColName')"
              data-index="name"
              :width="160"
              ellipsis
              tooltip
            />
            <a-table-column
              :title="t('deployList.colStatus')"
              :width="90"
              align="center"
            >
              <template #cell="{ record }">
                <StatusTag kind="task" :value="record.status" />
              </template>
            </a-table-column>
            <a-table-column
              :title="t('deployList.colCost')"
              :width="90"
              align="center"
            >
              <template #cell="{ record }">{{ stepCostText(record) }}</template>
            </a-table-column>
            <a-table-column
              :title="t('deployList.stepColError')"
              ellipsis
              tooltip
            >
              <template #cell="{ record }">
                <span :class="{ 'step-error-text': record.errorMsg }">{{
                  record.errorMsg || '-'
                }}</span>
              </template>
            </a-table-column>
          </template>
        </a-table>
      </template>
    </a-spin>
    <template #footer>
      <a-space>
        <a-button @click="visible = false">{{
          t('deployList.detailClose')
        }}</a-button>
        <a-button type="primary" @click="onOpenLogs">
          <template #icon><icon-code /></template>
          {{ t('deployList.logs') }}
        </a-button>
      </a-space>
    </template>
  </a-drawer>
</template>

<script setup lang="ts">
  /**
   * 任务详情抽屉：承载列表默认隐藏列的全部字段（Profile/JVM 参数/触发人/环境/续跑来源等），
   * 步骤明细独立拉取（page 仅返回活跃与失败任务的步骤）
   */
  import { ref, computed, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import StatusTag from '@/components/status-tag/index.vue';
  import { getTaskSteps, type TaskItem, type TaskStep } from '@/api/deploy';
  import { formatCost } from '@/utils';

  const props = defineProps<{
    visible: boolean;
    task: TaskItem | null;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'open-logs', task: TaskItem): void;
  }>();

  const { t } = useI18n();
  const loading = ref(false);
  const steps = ref<TaskStep[]>([]);

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  const doneStepCount = computed(
    () =>
      steps.value.filter(
        (s) => s.status === 'success' || s.status === 'skipped'
      ).length
  );

  /** 打开时拉取步骤明细（列表数据缺步骤时补充，已有则直接用） */
  watch(
    () => props.visible,
    async (visible) => {
      if (!visible || !props.task) {
        return;
      }
      if (props.task.steps?.length) {
        steps.value = props.task.steps;
        return;
      }
      loading.value = true;
      steps.value = [];
      try {
        const res = await getTaskSteps(props.task.id);
        steps.value = (res.data || [])
          .slice()
          .sort((a, b) => a.stepNo - b.stepNo);
      } catch {
        steps.value = [];
      } finally {
        loading.value = false;
      }
    }
  );

  /** 步骤耗时：起止齐全算差值，运行中显示进行中文案；耗时格式化与列表/卡片共用同一实现 */
  const stepCostText = (step: TaskStep) => {
    if (!step.startTime || !step.endTime) {
      return step.status === 'running' ? t('deployList.stepRunning') : '-';
    }
    const cost =
      new Date(step.endTime).getTime() - new Date(step.startTime).getTime();
    return Number.isNaN(cost) || cost < 0 ? '-' : formatCost(cost);
  };

  const onOpenLogs = () => {
    if (props.task) {
      emit('open-logs', props.task);
    }
  };
</script>

<style scoped lang="less">
  .detail-error {
    margin-bottom: 12px;
    word-break: break-all;
  }

  .detail-section-title {
    display: flex;
    gap: 8px;
    align-items: center;
    margin: 16px 0 8px;
    font-weight: 500;

    &:first-of-type {
      margin-top: 0;
    }

    .detail-steps-summary {
      color: var(--color-text-3);
      font-weight: 400;
      font-size: 12px;
    }
  }

  .detail-desc {
    margin-bottom: 4px;
  }

  .step-error-text {
    color: rgb(var(--red-6));
  }
</style>
