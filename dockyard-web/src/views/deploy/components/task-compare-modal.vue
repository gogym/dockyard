<template>
  <a-modal
    v-model:visible="visible"
    :title="t('deployList.compareTitle')"
    :width="720"
    :footer="false"
    unmount-on-close
  >
    <a-spin :loading="loading" style="width: 100%">
      <table v-if="taskA && taskB" class="diff-table">
        <thead>
          <tr>
            <th>{{ t('deployList.diffField') }}</th>
            <th>#{{ taskA.id }}</th>
            <th>#{{ taskB.id }}</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="row in compareFields"
            :key="row.key"
            :class="{ 'diff-changed': row.changed }"
          >
            <td class="diff-label">{{ row.label }}</td>
            <td class="diff-val">{{ row.va }}</td>
            <td class="diff-val">{{ row.vb }}</td>
          </tr>
        </tbody>
      </table>
      <a-empty
        v-else-if="!loading"
        :description="t('deployList.statusEmpty')"
      />
    </a-spin>
  </a-modal>
</template>

<script setup lang="ts">
  /**
   * 任务对比弹窗：选中恰好两条任务后逐字段 diff（高亮不一致项）。
   * 列表行是精简数据，打开时按 ID 各拉一次详情，保证 JVM 参数/时间等字段可比
   */
  import { ref, computed, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { formatCost } from '@/utils';
  import { getTaskDetail, type TaskItem } from '@/api/deploy';

  const props = defineProps<{
    visible: boolean;
    ids: Array<string | number>;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
  }>();

  const { t } = useI18n();
  const loading = ref(false);
  const taskA = ref<TaskItem | null>(null);
  const taskB = ref<TaskItem | null>(null);

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  /** 打开时拉取两条任务详情；请求异常由请求层统一提示，此处保持空态 */
  watch(
    () => props.visible,
    async (shown) => {
      if (!shown) {
        return;
      }
      const [idA, idB] = props.ids;
      loading.value = true;
      taskA.value = null;
      taskB.value = null;
      try {
        const [resA, resB] = await Promise.all([
          getTaskDetail(idA),
          getTaskDetail(idB),
        ]);
        taskA.value = resA.data || null;
        taskB.value = resB.data || null;
      } catch {
        // 请求层已统一提示
      } finally {
        loading.value = false;
      }
    }
  );

  /** 对比行：逐字段取两任务值，不一致时标记 changed 以高亮 */
  const compareFields = computed(() => {
    const a = taskA.value;
    const b = taskB.value;
    if (!a || !b) {
      return [];
    }
    const defs: { key: string; label: string; va: string; vb: string }[] = [
      {
        key: 'server',
        label: t('deployList.colServer'),
        va: a.serverName,
        vb: b.serverName,
      },
      {
        key: 'service',
        label: t('deployList.colService'),
        va: a.serviceName,
        vb: b.serviceName,
      },
      {
        key: 'action',
        label: t('deployList.colAction'),
        va: a.action,
        vb: b.action,
      },
      {
        key: 'tag',
        label: t('deployList.colTag'),
        va: a.deployTag,
        vb: b.deployTag,
      },
      {
        key: 'profile',
        label: t('deployList.colProfile'),
        va: a.profile || '-',
        vb: b.profile || '-',
      },
      {
        key: 'jvm',
        label: t('deployList.jvmOpts'),
        va: a.jvmOpts || '-',
        vb: b.jvmOpts || '-',
      },
      {
        key: 'trigger',
        label: t('deployList.colTriggerType'),
        va: a.triggerType,
        vb: b.triggerType,
      },
      {
        key: 'triggerBy',
        label: t('deployList.colTriggerBy'),
        va: a.triggerBy || '-',
        vb: b.triggerBy || '-',
      },
      {
        key: 'status',
        label: t('deployList.colStatus'),
        va: a.status,
        vb: b.status,
      },
      {
        key: 'cost',
        label: t('deployList.colCost'),
        va: formatCost(a.costMs),
        vb: formatCost(b.costMs),
      },
      {
        key: 'start',
        label: t('deployList.diffStart'),
        va: a.startTime || '-',
        vb: b.startTime || '-',
      },
      {
        key: 'end',
        label: t('deployList.diffEnd'),
        va: a.endTime || '-',
        vb: b.endTime || '-',
      },
      {
        key: 'created',
        label: t('deployList.colCreatedAt'),
        va: a.createdAt,
        vb: b.createdAt,
      },
    ];
    return defs.map((d) => ({ ...d, changed: d.va !== d.vb }));
  });
</script>

<style scoped lang="less">
  .diff-table {
    width: 100%;
    font-size: 13px;
    border-collapse: collapse;

    th,
    td {
      padding: 8px 12px;
      text-align: left;
      border: 1px solid var(--color-border-2);
    }

    th {
      color: var(--color-text-2);
      font-weight: 500;
      background: var(--color-fill-1);
    }

    .diff-label {
      width: 140px;
      color: var(--color-text-3);
    }

    .diff-val {
      word-break: break-all;
    }

    .diff-changed .diff-val {
      color: rgb(var(--orange-6));
      font-weight: 500;
      background: rgb(var(--orange-6) 0.08);
    }
  }
</style>
