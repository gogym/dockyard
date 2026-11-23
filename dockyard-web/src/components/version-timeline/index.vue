<template>
  <a-drawer
    :visible="visible"
    :title="t('serviceList.vtTitle', { name: serviceName })"
    :width="560"
    :footer="false"
    unmount-on-close
    @cancel="close"
    @close="close"
  >
    <a-spin :loading="loading" style="width: 100%">
      <!-- 版本对比工具条 -->
      <div class="vt-toolbar">
        <span class="vt-toolbar-label">{{ t('serviceList.vtCompare') }}</span>
        <a-select
          v-model="leftTaskId"
          size="small"
          class="vt-select"
          :placeholder="t('serviceList.vtLeft')"
        >
          <a-option
            v-for="item in items"
            :key="item.taskId"
            :value="item.taskId"
          >
            {{ item.tag }}（{{ item.endTime }}）
          </a-option>
        </a-select>
        <span class="vt-arrow">→</span>
        <a-select
          v-model="rightTaskId"
          size="small"
          class="vt-select"
          :placeholder="t('serviceList.vtRight')"
        >
          <a-option
            v-for="item in items"
            :key="item.taskId"
            :value="item.taskId"
          >
            {{ item.tag }}（{{ item.endTime }}）
          </a-option>
        </a-select>
        <a-button
          size="small"
          type="outline"
          :disabled="!canCompare"
          :loading="diffLoading"
          @click="openDiff"
        >
          {{ t('serviceList.vtCompareBtn') }}
        </a-button>
        <!-- 跨环境晋级：目标环境取晋级链上指向当前环境的环境 -->
        <a-button
          v-if="promoteTargets.length > 0 && has(['deploy:create'])"
          size="small"
          type="outline"
          status="success"
          @click="openPromote"
        >
          <template #icon><icon-arrow-right /></template>
          {{ t('serviceList.vtPromote') }}
        </a-button>
      </div>

      <!-- 时间线 -->
      <a-empty
        v-if="!loading && items.length === 0"
        :description="t('serviceList.vtEmpty')"
      />
      <a-timeline v-else class="vt-timeline">
        <a-timeline-item v-for="(item, idx) in items" :key="item.taskId">
          <div class="vt-item">
            <div class="vt-item-main">
              <div class="vt-item-head">
                <code class="vt-tag">{{ item.tag }}</code>
                <a-tag v-if="idx === 0" size="small" color="green">{{
                  t('serviceList.vtLatest')
                }}</a-tag>
                <a-tag v-if="item.profile" size="small">{{
                  item.profile
                }}</a-tag>
              </div>
              <div class="vt-item-sub">
                {{ item.endTime }} · {{ triggerLabel(item.triggerType) }}
                <template v-if="item.triggerBy">
                  · {{ item.triggerBy }}</template
                >
                · {{ t('serviceList.vtCost') }} {{ formatCost(item.costMs) }}
              </div>
            </div>
            <a-button
              v-permission="['deploy:create']"
              size="mini"
              type="text"
              status="warning"
              @click="onRollback(item)"
            >
              {{ t('serviceList.vtRollback') }}
            </a-button>
          </div>
        </a-timeline-item>
      </a-timeline>
    </a-spin>

    <!-- 版本对比弹窗 -->
    <a-modal
      v-model:visible="diffVisible"
      :title="t('serviceList.vtDiffTitle')"
      :width="860"
      :footer="false"
      unmount-on-close
    >
      <a-spin :loading="diffLoading" style="width: 100%">
        <div class="vt-diff-head">
          <div class="vt-diff-side">
            <div class="vt-diff-side-label">{{ t('serviceList.vtLeft') }}</div>
            <code class="vt-tag">{{ diffData?.left.tag || '-' }}</code>
            <div class="vt-diff-side-sub">{{ diffData?.left.endTime }}</div>
          </div>
          <div class="vt-diff-side">
            <div class="vt-diff-side-label">{{ t('serviceList.vtRight') }}</div>
            <code class="vt-tag">{{ diffData?.right.tag || '-' }}</code>
            <div class="vt-diff-side-sub">{{ diffData?.right.endTime }}</div>
          </div>
        </div>

        <div
          v-for="row in diffRows"
          :key="row.index"
          class="vt-diff-row"
          :class="`is-${row.status}`"
        >
          <div class="vt-diff-row-head">
            <span class="vt-diff-row-no">#{{ row.index + 1 }}</span>
            <span class="vt-diff-row-name">{{
              row.left?.name || row.right?.name
            }}</span>
            <a-tag size="small">{{ row.left?.type || row.right?.type }}</a-tag>
            <a-tag
              size="small"
              :color="
                {
                  same: 'green',
                  diff: 'orangered',
                  added: 'arcoblue',
                  removed: 'gray',
                }[row.status]
              "
            >
              {{ t(`serviceList.vtStatus_${row.status}`) }}
            </a-tag>
          </div>
          <div v-if="row.status === 'diff'" class="vt-diff-body">
            <pre class="vt-diff-code">{{ prettyConfig(row.left) }}</pre>
            <pre class="vt-diff-code">{{ prettyConfig(row.right) }}</pre>
          </div>
        </div>
        <a-empty
          v-if="diffData && diffRows.length === 0"
          :description="t('serviceList.vtDiffEmpty')"
        />
      </a-spin>
    </a-modal>

    <!-- 跨环境晋级弹窗 -->
    <a-modal
      v-model:visible="promoteVisible"
      :title="t('serviceList.vtPromoteTitle')"
      :width="480"
      :mask-closable="false"
      unmount-on-close
      @before-ok="onPromoteSubmit"
    >
      <a-form :model="promoteForm" layout="vertical">
        <a-form-item :label="t('serviceList.vtPromoteFrom')">
          <a-input :model-value="fromEnvLabel" disabled />
        </a-form-item>
        <a-form-item
          field="toEnvId"
          :label="t('serviceList.vtPromoteTo')"
          required
        >
          <a-select v-model="promoteForm.toEnvId">
            <a-option
              v-for="env in promoteTargets"
              :key="env.id"
              :value="env.id"
            >
              {{ env.name }}（{{ env.code }}）
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          field="deployTag"
          :label="t('serviceList.vtPromoteTag')"
          :help="t('serviceList.vtPromoteTagHint')"
        >
          <a-input
            v-model="promoteForm.deployTag"
            :max-length="64"
            allow-clear
          />
        </a-form-item>
      </a-form>
    </a-modal>
  </a-drawer>
</template>

<script lang="ts" setup>
  import { ref, reactive, computed, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message, Modal } from '@arco-design/web-vue';
  import {
    fetchVersionTimeline,
    fetchVersionDiff,
    rollbackDeploy,
    type VersionTimelineItem,
    type VersionSnapshot,
    type VersionStepSnapshot,
  } from '@/api/deploy';
  import { listEnvs, promoteDeploy, type EnvInfo } from '@/api/env';
  import type { Id } from '@/api/id';
  import usePermission from '@/hooks/permission';
  import { formatCost } from '@/utils';

  const props = defineProps<{
    visible: boolean;
    serverId?: Id;
    serviceId?: Id;
    serviceName?: string;
    /** 当前服务器归属环境ID（空表示未纳管环境维度，隐藏晋级入口） */
    serverEnvId?: Id | null;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'rolled-back'): void;
    (e: 'promoted'): void;
  }>();

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const items = ref<VersionTimelineItem[]>([]);
  // 环境列表（晋级目标解析用）
  const envs = ref<EnvInfo[]>([]);

  const close = () => emit('update:visible', false);

  const load = async () => {
    if (!props.serverId || !props.serviceId) {
      return;
    }
    loading.value = true;
    try {
      const { data } = await fetchVersionTimeline(
        props.serverId,
        props.serviceId
      );
      items.value = data || [];
    } finally {
      loading.value = false;
    }
  };

  const loadEnvs = async () => {
    try {
      const { data } = await listEnvs();
      envs.value = data || [];
    } catch {
      envs.value = [];
    }
  };

  // ---------- 版本对比 ----------
  const leftTaskId = ref<Id>();
  const rightTaskId = ref<Id>();
  const diffVisible = ref(false);
  const diffLoading = ref(false);
  const diffData = ref<{
    left: VersionSnapshot;
    right: VersionSnapshot;
  } | null>(null);

  watch(
    () => props.visible,
    (visible) => {
      if (visible) {
        leftTaskId.value = undefined;
        rightTaskId.value = undefined;
        diffVisible.value = false;
        load();
        loadEnvs();
      }
    },
    { immediate: true }
  );

  /** 触发方式展示（snake_case 转 deployList.triggerXxx 键，缺失时回退原值） */
  const triggerLabel = (triggerType?: string | null) => {
    if (!triggerType) {
      return '-';
    }
    const camel = triggerType
      .split('_')
      .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
      .join('');
    const key = `deployList.trigger${camel}`;
    const label = t(key);
    return label === key ? triggerType : label;
  };

  const canCompare = computed(
    () =>
      !!leftTaskId.value &&
      !!rightTaskId.value &&
      leftTaskId.value !== rightTaskId.value
  );

  /** 键序无关的稳定序列化，用于配置深比较 */
  const sortValue = (value: unknown): unknown => {
    if (Array.isArray(value)) {
      return value.map(sortValue);
    }
    if (value && typeof value === 'object') {
      return Object.fromEntries(
        Object.entries(value as Record<string, unknown>)
          .sort(([a], [b]) => a.localeCompare(b))
          .map(([key, val]) => [key, sortValue(val)])
      );
    }
    return value;
  };

  const prettyConfig = (step?: VersionStepSnapshot | null) =>
    step ? JSON.stringify(sortValue(step.config), null, 2) : '-';

  interface DiffRow {
    index: number;
    status: 'same' | 'diff' | 'added' | 'removed';
    left: VersionStepSnapshot | null;
    right: VersionStepSnapshot | null;
  }

  /** 按步骤序号对齐对比（仅展示行，diff 行展开双侧配置） */
  const diffRows = computed<DiffRow[]>(() => {
    if (!diffData.value) {
      return [];
    }
    const leftSteps = diffData.value.left.steps || [];
    const rightSteps = diffData.value.right.steps || [];
    const max = Math.max(leftSteps.length, rightSteps.length);
    const rows: DiffRow[] = [];
    for (let i = 0; i < max; i++) {
      const left = leftSteps[i] || null;
      const right = rightSteps[i] || null;
      let status: DiffRow['status'];
      if (!left) {
        status = 'added';
      } else if (!right) {
        status = 'removed';
      } else if (
        JSON.stringify(sortValue(left.config)) ===
        JSON.stringify(sortValue(right.config))
      ) {
        status = 'same';
      } else {
        status = 'diff';
      }
      rows.push({ index: i, status, left, right });
    }
    return rows;
  });

  const openDiff = async () => {
    if (!canCompare.value) {
      return;
    }
    diffLoading.value = true;
    try {
      const { data } = await fetchVersionDiff(
        leftTaskId.value!,
        rightTaskId.value!
      );
      diffData.value = data;
      diffVisible.value = true;
    } finally {
      diffLoading.value = false;
    }
  };

  // ---------- 回滚 ----------
  const onRollback = (item: VersionTimelineItem) => {
    if (!props.serverId || !props.serviceId) {
      return;
    }
    Modal.confirm({
      title: t('serviceList.vtRollbackTitle'),
      content: t('serviceList.vtRollbackContent', {
        name: props.serviceName || '',
        tag: item.tag,
      }),
      okButtonProps: { status: 'warning' },
      hideCancel: false,
      onOk: async () => {
        await rollbackDeploy(props.serverId!, props.serviceId!, item.tag);
        Message.success(t('serviceList.vtRollbackStarted'));
        emit('rolled-back');
      },
    });
  };

  // ---------- 跨环境晋级 ----------
  const promoteVisible = ref(false);
  const promoteForm = reactive({
    toEnvId: undefined as Id | undefined,
    deployTag: '',
  });

  // 环境 ID 一边可能来自 props 透传（经 route/storage 往返类型会变），故按字符串比
  const fromEnv = computed(() =>
    props.serverEnvId
      ? envs.value.find(
          (env) => String(env.id) === String(props.serverEnvId)
        ) || null
      : null
  );

  /** 晋级链上指向当前环境的环境（可晋级目标） */
  const promoteTargets = computed(() =>
    props.serverEnvId
      ? envs.value.filter(
          (env) => String(env.promoteFrom) === String(props.serverEnvId)
        )
      : []
  );

  const fromEnvLabel = computed(() =>
    fromEnv.value ? `${fromEnv.value.name}（${fromEnv.value.code}）` : '-'
  );

  /** 默认取来源环境最近一次成功版本（时间线首项） */
  const openPromote = () => {
    promoteForm.toEnvId = promoteTargets.value[0]?.id;
    promoteForm.deployTag = items.value[0]?.tag || '';
    promoteVisible.value = true;
  };

  const onPromoteSubmit = async () => {
    if (!props.serviceId || !props.serverEnvId || !promoteForm.toEnvId) {
      return false;
    }
    try {
      await promoteDeploy({
        serviceId: props.serviceId,
        fromEnvId: props.serverEnvId,
        toEnvId: promoteForm.toEnvId,
        deployTag: promoteForm.deployTag.trim() || undefined,
      });
      Message.success(t('serviceList.vtPromoteStarted'));
      emit('promoted');
      return true;
    } catch {
      return false;
    }
  };
</script>

<style scoped lang="less">
  .vt-toolbar {
    display: flex;
    gap: 8px;
    align-items: center;
    margin-bottom: 16px;
    padding: 8px 12px;
    background: var(--color-fill-2);
    border-radius: 4px;

    .vt-toolbar-label {
      flex-shrink: 0;
      color: var(--color-text-2);
      font-size: 13px;
    }

    .vt-select {
      flex: 1;
      min-width: 0;
    }

    .vt-arrow {
      color: var(--color-text-3);
    }
  }

  .vt-timeline {
    padding-left: 4px;
  }

  .vt-item {
    display: flex;
    gap: 8px;
    align-items: center;
    justify-content: space-between;
    padding: 2px 0;

    .vt-item-main {
      min-width: 0;
    }

    .vt-item-head {
      display: flex;
      gap: 6px;
      align-items: center;
    }

    .vt-item-sub {
      margin-top: 2px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .vt-tag {
    padding: 1px 6px;
    color: var(--color-text-1);
    font-weight: 600;
    font-size: 12px;
    background: var(--color-fill-3);
    border-radius: 3px;
  }

  .vt-diff-head {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 12px;
    margin-bottom: 16px;

    .vt-diff-side {
      padding: 10px 12px;
      background: var(--color-fill-2);
      border-radius: 4px;
    }

    .vt-diff-side-label {
      margin-bottom: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }

    .vt-diff-side-sub {
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .vt-diff-row {
    margin-bottom: 8px;
    overflow: hidden;
    border: 1px solid var(--color-border-2);
    border-radius: 4px;

    &.is-diff {
      border-color: rgb(var(--orange-6));
    }

    .vt-diff-row-head {
      display: flex;
      gap: 8px;
      align-items: center;
      padding: 6px 10px;
      background: var(--color-fill-1);
    }

    .vt-diff-row-no {
      color: var(--color-text-3);
      font-size: 12px;
    }

    .vt-diff-row-name {
      font-weight: 500;
    }

    .vt-diff-body {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 8px;
      padding: 8px;

      .vt-diff-code {
        max-height: 240px;
        margin: 0;
        padding: 8px;
        overflow: auto;
        font-size: 12px;
        line-height: 1.5;
        background: var(--color-fill-2);
        border-radius: 3px;
      }
    }
  }
</style>
