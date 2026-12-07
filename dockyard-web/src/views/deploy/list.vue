<template>
  <div class="deploy-list">
    <a-card class="general-card" :title="t('deployList.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-select
          v-model="query.serverId"
          :placeholder="t('deployList.serverPlaceholder')"
          allow-clear
          style="width: 200px"
          @change="search"
        >
          <a-option v-for="s in servers" :key="s.id" :value="s.id">{{
            s.name
          }}</a-option>
        </a-select>
        <a-select
          v-model="query.envId"
          :placeholder="t('deployList.envPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option v-for="env in envOptions" :key="env.id" :value="env.id">{{
            env.name
          }}</a-option>
          <a-option :value="0">{{ t('deployList.envUnbound') }}</a-option>
        </a-select>
        <a-select
          v-model="query.status"
          :placeholder="t('deployList.statusPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option value="pending">{{
            t('deployList.statusPending')
          }}</a-option>
          <a-option value="awaiting_approval">{{
            t('deployList.statusAwaitingApproval')
          }}</a-option>
          <a-option value="running">{{
            t('deployList.statusRunning')
          }}</a-option>
          <a-option value="success">{{
            t('deployList.statusSuccess')
          }}</a-option>
          <a-option value="failed">{{ t('deployList.statusFailed') }}</a-option>
          <a-option value="canceled">{{
            t('deployList.statusCanceled')
          }}</a-option>
        </a-select>
        <a-input
          v-model="query.serviceName"
          :placeholder="t('deployList.servicePlaceholder')"
          allow-clear
          style="width: 180px"
          @clear="search"
          @press-enter="search"
        />
        <a-select
          v-model="query.triggerType"
          :placeholder="t('deployList.triggerPlaceholder')"
          allow-clear
          style="width: 130px"
          @change="search"
        >
          <a-option value="manual">{{
            t('deployList.triggerManual')
          }}</a-option>
          <a-option value="webhook">{{
            t('deployList.triggerWebhook')
          }}</a-option>
          <a-option value="cron">{{ t('deployList.triggerCron') }}</a-option>
          <a-option value="rollback">{{
            t('deployList.triggerRollback')
          }}</a-option>
          <a-option value="auto_rollback">{{
            t('deployList.triggerAutoRollback')
          }}</a-option>
          <a-option value="retry">{{ t('deployList.triggerRetry') }}</a-option>
        </a-select>
        <a-range-picker
          v-model="timeRange"
          show-time
          value-format="timestamp"
          :placeholder="[t('deployList.beginTime'), t('deployList.endTime')]"
          style="width: 340px"
          @change="onRangeChange"
        />
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('deployList.search') }}
        </a-button>
        <a-button @click="resetQuery">{{ t('deployList.reset') }}</a-button>
        <!-- 保存的筛选视图：一键切换常用筛选组合（localStorage 持久化） -->
        <a-select
          data-tour="deploy-filter-view"
          :model-value="undefined"
          :placeholder="t('deployList.filterViewPlaceholder')"
          style="width: 150px"
          @change="onPickFilterView"
        >
          <a-option
            v-for="view in filterViews"
            :key="view.name"
            :value="view.name"
          >
            <div class="filter-view-option">
              <span class="filter-view-name">{{ view.name }}</span>
              <icon-close @click.stop="removeFilterView(view.name)" />
            </div>
          </a-option>
        </a-select>
        <a-button
          v-if="filterViews.length < FILTER_VIEWS_MAX"
          @click="openSaveView"
        >
          <template #icon><icon-save /></template>
        </a-button>
        <a-button
          v-permission="['deploy:create']"
          type="primary"
          status="success"
          data-tour="deploy-create"
          @click="openCreateModal"
        >
          <template #icon><icon-launch /></template>
          {{ t('deployList.create') }}
        </a-button>
        <a-button
          type="text"
          size="small"
          data-tour="deploy-tour-btn"
          @click="onTourReplay"
        >
          <template #icon><icon-play-circle /></template>
          {{ t('tour.replay') }}
        </a-button>
        <TableColumnSetting
          :columns="columnMetas"
          :hidden="cols.hidden.value"
          :widths="cols.widths.value"
          :title="t('tableColumn.setting')"
          :button-text="t('tableColumn.button')"
          :reset-text="t('tableColumn.reset')"
          @toggle="cols.toggle"
          @reset="cols.reset"
          @set-width="cols.setWidth"
        />
      </div>

      <!-- 表格 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :size="tableSize"
        :row-selection="{ type: 'checkbox', showCheckedAll: true }"
        v-model:selected-keys="selectedKeys"
        :scroll="{ x: 1560 }"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            v-if="cols.isVisible('id')"
            :title="'ID'"
            data-index="id"
            :width="cols.getWidth('id')"
          />
          <a-table-column
            v-if="cols.isVisible('serverName')"
            :title="t('deployList.colServer')"
            data-index="serverName"
            :width="cols.getWidth('serverName')"
          />
          <a-table-column
            v-if="cols.isVisible('serviceName')"
            :title="t('deployList.colService')"
            data-index="serviceName"
            :width="cols.getWidth('serviceName')"
          />
          <a-table-column
            v-if="cols.isVisible('action')"
            :title="t('deployList.colAction')"
            :width="cols.getWidth('action')"
          >
            <template #cell="{ record }">
              <StatusTag kind="action" :value="record.action" />
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('tag')"
            :title="t('deployList.colTag')"
            :width="cols.getWidth('tag')"
          >
            <template #cell="{ record }">
              <a-tag v-if="record.triggerType === 'rollback'" color="purple">
                {{ record.deployTag }} (rollback)
              </a-tag>
              <span v-else>{{ record.deployTag }}</span>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('profile')"
            :title="t('deployList.colProfile')"
            :width="cols.getWidth('profile')"
          >
            <template #cell="{ record }">{{ record.profile || '-' }}</template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('status')"
            :title="t('deployList.colStatus')"
            :width="cols.getWidth('status')"
          >
            <template #cell="{ record }">
              <!-- 取消中过渡态：接口只中止命令，终态由执行线程异步落库，期间行显示“取消中” -->
              <a-tag v-if="isCanceling(record)" color="gray">
                <icon-loading spin /> {{ t('deployList.canceling') }}
              </a-tag>
              <a-tooltip
                v-else-if="record.status === 'failed' && failedStepText(record)"
                :content="failedStepText(record)"
                position="tl"
              >
                <StatusTag kind="task" value="failed" />
              </a-tooltip>
              <StatusTag v-else kind="task" :value="record.status" />
              <div
                v-if="record.status === 'running' && rowProgress(record)"
                class="row-progress"
              >
                <a-progress
                  class="row-progress-bar"
                  :percent="rowProgress(record)!.percent"
                  size="small"
                  :show-text="false"
                />
                <span class="row-progress-text">{{
                  rowProgress(record)!.text
                }}</span>
              </div>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('triggerType')"
            :title="t('deployList.colTriggerType')"
            :width="cols.getWidth('triggerType')"
          >
            <template #cell="{ record }">
              <StatusTag kind="trigger" :value="record.triggerType" />
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('triggerBy')"
            :title="t('deployList.colTriggerBy')"
            data-index="triggerBy"
            :width="cols.getWidth('triggerBy')"
          />
          <a-table-column
            v-if="cols.isVisible('cost')"
            :title="t('deployList.colCost')"
            :width="cols.getWidth('cost')"
          >
            <template #cell="{ record }">{{
              formatCost(record.costMs)
            }}</template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('createdAt')"
            :title="t('deployList.colCreatedAt')"
            data-index="createdAt"
            :width="cols.getWidth('createdAt')"
          />
          <a-table-column
            :title="t('deployList.colOperation')"
            :width="260"
            :fixed="'right'"
          >
            <template #cell="{ record }">
              <a-button size="mini" type="text" @click="openDetail(record)">{{
                t('deployList.colDetail')
              }}</a-button>
              <a-button size="mini" type="text" @click="openLogs(record)">{{
                t('deployList.logs')
              }}</a-button>
              <a-button
                v-if="!isTaskFinished(record.status) && !isCanceling(record)"
                v-permission="['deploy:cancel']"
                size="mini"
                type="text"
                status="warning"
                @click="onCancel(record)"
              >
                {{ t('deployList.cancel') }}
              </a-button>
              <a-button
                v-if="record.status === 'failed'"
                v-permission="['deploy:create']"
                size="mini"
                type="text"
                :loading="retryingIds.has(String(record.id))"
                @click="onRetry(record)"
              >
                {{ t('deployList.retry') }}
              </a-button>
              <a-button
                v-if="record.status === 'awaiting_approval'"
                v-permission="['deploy:approve']"
                size="mini"
                type="text"
                status="success"
                :loading="approvingIds.has(String(record.id))"
                @click="onApprove(record)"
              >
                {{ t('deployList.approve') }}
              </a-button>
              <a-button
                v-if="record.status === 'awaiting_approval'"
                v-permission="['deploy:approve']"
                size="mini"
                type="text"
                status="danger"
                @click="openRejectModal(record)"
              >
                {{ t('deployList.reject') }}
              </a-button>
              <a-button
                v-if="record.status === 'success'"
                v-permission="['deploy:create']"
                size="mini"
                type="text"
                status="danger"
                @click="openRollbackModal(record)"
              >
                {{ t('deployList.rollback') }}
              </a-button>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('deployList.emptyTitle')"
            :description="t('deployList.emptyDesc')"
          >
            <a-button
              v-if="has(['deploy:create'])"
              type="primary"
              size="small"
              @click="openCreateModal"
              >{{ t('deployList.create') }}</a-button
            >
          </EmptyState>
        </template>
      </a-table>

      <!-- 选中操作条：对比（全员，选中恰好 2 项）+ 批量取消/审批/重试（按权限点显隐） -->
      <div v-if="selectedKeys.length > 0" class="batch-bar">
        <a-space>
          <span>{{
            t('deployList.selected', { count: selectedKeys.length })
          }}</span>
          <a-tag v-if="selectedOffPageCount > 0" size="small" color="gray">
            {{ t('deployList.selectedAcrossPages') }}
          </a-tag>
          <a-button
            size="small"
            type="outline"
            :disabled="selectedKeys.length !== 2"
            @click="openCompare"
          >
            {{ t('deployList.compare') }}
          </a-button>
          <a-button size="small" type="outline" @click="onBatchExport">
            <template #icon><icon-download /></template>
            {{ t('deployList.batchExport') }}
          </a-button>
          <a-popconfirm
            v-if="has(['deploy:cancel'])"
            :content="
              t('deployList.batchCancelConfirm', {
                count: selectedCancellableCount,
              })
            "
            @ok="onBatchCancel"
          >
            <a-button
              size="small"
              type="outline"
              status="danger"
              :disabled="selectedCancellableCount === 0"
              :loading="batchCanceling"
            >
              {{ t('deployList.batchCancel') }}
            </a-button>
          </a-popconfirm>
          <span v-permission="['deploy:approve']">
            <a-popconfirm
              :content="
                t('deployList.batchApproveConfirm', {
                  count: selectedApprovableCount,
                })
              "
              @ok="onBatchApprove"
            >
              <a-button
                size="small"
                type="outline"
                status="success"
                :disabled="selectedApprovableCount === 0"
                :loading="batchApproving"
              >
                {{ t('deployList.batchApprove') }}
              </a-button>
            </a-popconfirm>
          </span>
          <span v-permission="['deploy:create']">
            <a-popconfirm
              :content="
                t('deployList.batchRetryConfirm', {
                  count: selectedFailedCount,
                })
              "
              @ok="onBatchRetry"
            >
              <a-button
                size="small"
                type="outline"
                status="warning"
                :disabled="selectedFailedCount === 0"
                :loading="batchRetrying"
              >
                {{ t('deployList.batchRetry') }}
              </a-button>
            </a-popconfirm>
          </span>
          <a-button size="small" type="text" @click="selectedKeys = []">
            {{ t('deployList.clearSelection') }}
          </a-button>
        </a-space>
      </div>
    </a-card>

    <!-- 发起部署（含部署前预检与生产二次确认） -->
    <CreateDeployModal
      v-model:visible="createVisible"
      :servers="servers"
      :services="services"
      :env-options="envOptions"
      :default-server-id="query.serverId"
      @deployed="onDeployed"
    />

    <!-- 回滚对话框 -->
    <RollbackTaskModal
      v-model:visible="rollbackVisible"
      :task="rollbackTask"
      @rolled-back="loadData"
    />

    <!-- 驳回对话框 -->
    <RejectTaskModal
      v-model:visible="rejectVisible"
      :task="rejectTaskItem"
      @rejected="loadData"
    />

    <!-- 任务对比 -->
    <TaskCompareModal v-model:visible="compareVisible" :ids="selectedKeys" />

    <!-- 任务详情抽屉 -->
    <DeployDetailDrawer
      v-model:visible="detailVisible"
      :task="detailTask"
      @open-logs="onDetailOpenLogs"
    />

    <!-- 实时日志抽屉（日志流、步骤时间轴、搜索与渲染窗口见组件） -->
    <TaskLogDrawer
      v-model:visible="logsVisible"
      :task="logTask"
      @refresh="loadData"
      @retry="onGraphRetry"
    />

    <!-- 保存筛选视图：命名当前筛选组合 -->
    <a-modal
      v-model:visible="saveViewVisible"
      :title="t('deployList.filterViewSaveTitle')"
      :width="420"
      unmount-on-close
      @before-ok="confirmSaveView"
    >
      <a-form :model="{}" layout="vertical">
        <a-form-item :label="t('deployList.filterViewName')" required>
          <a-input
            v-model="saveViewName"
            :max-length="30"
            :placeholder="t('deployList.filterViewNamePh')"
          />
        </a-form-item>
        <div class="filter-view-summary">{{ filterViewSummary }}</div>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue';
  import { ACTIVE_TASK_REFRESH_INTERVAL_MS } from '@/constants';
  import { formatCost } from '@/utils';
  import { useRoute } from 'vue-router';
  import { useI18n } from 'vue-i18n';
  import { Message, Modal } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import {
    pageTasks,
    cancelTask,
    batchCancelTasks,
    batchApproveTasks,
    retryTask,
    approveTask,
    getTaskDetail,
    isTaskFinished,
    type BatchResult,
    type TaskItem,
  } from '@/api/deploy';
  import { pageServers, type ServerItem } from '@/api/server';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import { listEnvs, type EnvInfo } from '@/api/env';
  import type { Id } from '@/api/id';
  import { startTour, type TourStep, type TourBtnText } from '@/hooks/use-tour';
  import { usePolling } from '@/hooks/use-polling';
  import usePermission from '@/hooks/permission';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import useQueryPersist from '@/hooks/query-persist';
  import useTableColumns, { type ColumnMeta } from '@/hooks/table-columns';
  import useTableDensity from '@/hooks/table-density';
  import { useFilterViews } from '@/hooks/filter-views';
  import TableColumnSetting from '@/components/table-column-setting/index.vue';
  import DeployDetailDrawer from '@/views/deploy/components/deploy-detail-drawer.vue';
  import TaskCompareModal from '@/views/deploy/components/task-compare-modal.vue';
  import RollbackTaskModal from '@/views/deploy/components/rollback-task-modal.vue';
  import RejectTaskModal from '@/views/deploy/components/reject-task-modal.vue';
  import CreateDeployModal from '@/views/deploy/components/create-deploy-modal.vue';
  import TaskLogDrawer from '@/views/deploy/components/task-log-drawer.vue';

  const { t } = useI18n();
  const { has } = usePermission();
  const route = useRoute();
  const loading = ref(false);
  const tableData = ref<TaskItem[]>([]);
  const selectedKeys = ref<Id[]>([]);

  /**
   * 已加载行的按 ID 快照。勾选是跨页保留的（arco 受控 selectedKeys 不随翻页清空），
   * 但批量按钮只能看到当前页 tableData，会把其它页已勾选的行静默漏掉；
   * 统计与目标集改为读快照，且当前页数据始终覆盖快照，避免用过期状态判断可取消/可重试。
   */
  const rowCache = ref(new Map<string, TaskItem>());
  const taskById = computed(() => {
    const map = new Map(rowCache.value);
    tableData.value.forEach((task) => map.set(String(task.id), task));
    return map;
  });
  const selectedTasks = computed(() =>
    selectedKeys.value
      .map((key) => taskById.value.get(String(key)))
      .filter((task): task is TaskItem => !!task)
  );
  /** 勾选中不在当前页的条数，用于提示"这些行翻页后仍会参与批量操作" */
  const pageIdSet = computed(
    () => new Set(tableData.value.map((task) => String(task.id)))
  );
  const selectedOffPageCount = computed(
    () =>
      selectedKeys.value.filter((key) => !pageIdSet.value.has(String(key)))
        .length
  );
  const servers = ref<ServerItem[]>([]);
  const services = ref<ServiceItem[]>([]);
  // 环境候选（列表筛选与创建弹窗提示共用）
  const envOptions = ref<EnvInfo[]>([]);

  /**
   * URL 上会作为筛选条件入口的参数：带任意一个即视为「深链/下钻进入」，
   * 此时以 URL 为准且不恢复持久化筛选——报表下钻带的是 serviceName+时间窗，
   * 若被上一次 sessionStorage 条件覆盖，用户看到的就不是刚点的那一格数据
   */
  const DEEP_LINK_KEYS = [
    'status',
    'serviceName',
    'beginTime',
    'endTime',
    'envId',
    'taskId',
    'action',
  ];
  const enteredByDeepLink = DEEP_LINK_KEYS.some(
    (key) => route.query[key] !== undefined && route.query[key] !== ''
  );

  /** URL 时间戳参数：非法值按未传处理，避免 NaN 进入查询条件 */
  const toTimestamp = (value: unknown): number | undefined => {
    if (value === undefined || value === null || value === '') {
      return undefined;
    }
    const num = Number(value);
    return Number.isFinite(num) ? num : undefined;
  };

  /**
   * URL 上的 ID：查询串永远是字符串，而本系统的环境等预设 ID 是安全整数、下拉选项绑的是 number，
   * 不还原成 number 就选不中；超出安全整数范围的雪花 ID 保持字符串（转 Number 会丢精度）
   */
  const toQueryId = (value: unknown): Id | undefined => {
    if (value === undefined || value === null || value === '') {
      return undefined;
    }
    const raw = String(value);
    const num = Number(raw);
    return Number.isSafeInteger(num) ? num : raw;
  };

  const query = reactive({
    serverId: undefined as Id | undefined,
    envId: toQueryId(route.query.envId), // 0=仅未纳管环境任务
    // 支持通知中心深链跳转携带的 status 预置筛选
    status: (route.query.status as string) || undefined,
    triggerType: undefined as string | undefined,
    serviceName: (route.query.serviceName as string) || '',
    beginTime: toTimestamp(route.query.beginTime),
    endTime: toTimestamp(route.query.endTime),
    pageNum: 1,
    pageSize: 10,
  });
  const timeRange = ref<(string | number | Date)[]>([]);
  if (query.beginTime && query.endTime) {
    timeRange.value = [query.beginTime, query.endTime];
  }
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  useQueryPersist('deploy', query, {
    enabled: !enteredByDeepLink,
    onRestored: () => {
      if (query.beginTime && query.endTime) {
        timeRange.value = [query.beginTime, query.endTime];
      }
    },
  });

  // 列显隐与列宽配置；全局表格密度
  const columnMetas = computed<ColumnMeta[]>(() => [
    // 默认隐藏低频列（详情抽屉中可查看）：ID/Profile/触发方式/触发人
    { key: 'id', title: 'ID', width: 90, defaultVisible: false },
    { key: 'serverName', title: t('deployList.colServer'), width: 120 },
    { key: 'serviceName', title: t('deployList.colService'), width: 180 },
    { key: 'action', title: t('deployList.colAction'), width: 90 },
    { key: 'tag', title: t('deployList.colTag'), width: 140 },
    {
      key: 'profile',
      title: t('deployList.colProfile'),
      width: 100,
      defaultVisible: false,
    },
    { key: 'status', title: t('deployList.colStatus'), width: 110 },
    {
      key: 'triggerType',
      title: t('deployList.colTriggerType'),
      width: 100,
      defaultVisible: false,
    },
    {
      key: 'triggerBy',
      title: t('deployList.colTriggerBy'),
      width: 100,
      defaultVisible: false,
    },
    { key: 'cost', title: t('deployList.colCost'), width: 100 },
    { key: 'createdAt', title: t('deployList.colCreatedAt'), width: 170 },
  ]);
  // 存储版本 v2：本次将 ID/Profile/触发方式/触发人设为默认隐藏，旧 key（v1）里存的是“全显示”，
  // 会覆盖新默认值导致默认隐藏不生效，故换新 key 让新默认直接生效（旧显隐/列宽偏好不迁移，代价极小）
  const cols = useTableColumns('deploy.columns.v2', columnMetas.value);
  const { size: tableSize } = useTableDensity();

  // ---------- 列表 ----------
  // 取消中过渡态：取消接口同步中止命令通道（杀子进程/断 SSH），但 canceled 终态由执行线程收尾时落库，
  // 期间列表行显示“取消中”，避免用户误以为取消没生效
  const cancelingIds = ref<Set<string>>(new Set());
  let cancelRecheckTimers: number[] = [];

  /** 行是否处于“取消中”过渡态（已发起取消但状态尚未翻到终态） */
  const isCanceling = (record: TaskItem): boolean =>
    cancelingIds.value.has(String(record.id)) && !isTaskFinished(record.status);

  /**
   * 行内迷你进度：running 任务显示已完成步数与当前步骤名（page 现返回活跃任务步骤）
   * 看进度无需再点开日志抽屉
   */
  interface RowProgressInfo {
    percent: number;
    text: string;
  }
  const rowProgress = (record: TaskItem): RowProgressInfo | null => {
    const steps = record.steps || [];
    if (!steps.length) {
      return null;
    }
    const done = steps.filter(
      (s) => s.status === 'success' || s.status === 'skipped'
    ).length;
    const current = steps.find((s) => s.status === 'running');
    return {
      percent: Math.round((done / steps.length) * 100),
      text: current
        ? t('deployList.rowStepProgress', {
            done,
            total: steps.length,
            current: current.name,
          })
        : `${done}/${steps.length}`,
    };
  };

  /** 失败根因前置：tooltip 直接给出失败步骤与原因（steps 缺失时退回任务级 errorMsg） */
  const failedStepText = (record: TaskItem): string => {
    const failed = (record.steps || []).find((s) => s.status === 'failed');
    if (!failed) {
      return record.errorMsg || '';
    }
    const reason = failed.errorMsg || record.errorMsg || '-';
    const short = reason.length > 120 ? `${reason.slice(0, 120)}…` : reason;
    return t('deployList.failedStepRoot', {
      no: failed.stepNo,
      name: failed.name,
      error: short,
    });
  };

  /** 已翻到终态或已不在列表中的取消标记清除（各次刷新均触发，兜底收敛） */
  const pruneCanceling = () => {
    cancelingIds.value.forEach((id) => {
      const task = tableData.value.find((item) => String(item.id) === id);
      if (!task || isTaskFinished(task.status)) {
        cancelingIds.value.delete(id);
      }
    });
  };

  // loadData 请求序号（防陈旧响应覆盖）
  let loadSeq = 0;

  const loadData = async (silent = false) => {
    // 请求序号：5s 轮询与用户翻页/筛选并发时，慢响应后到会覆盖新结果，仅允许最新一次写表
    const seq = ++loadSeq;
    loading.value = true;
    try {
      const res = await pageTasks(
        { ...query },
        {
          // 新请求自动取消同键在途旧请求；轮询传 silent 关掉逐条 toast（聚合为一条重试提示）
          requestKey: 'deploy-page',
          customConfig: { showError: !silent },
        }
      );
      if (seq !== loadSeq) {
        return;
      }
      const list = res.data?.list || [];
      tableData.value = list;
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
      list.forEach((task) => rowCache.value.set(String(task.id), task));
      // 只留住当前页与仍勾选的行，避免快照无限增长
      const keptIds = new Set(selectedKeys.value.map((key) => String(key)));
      rowCache.value.forEach((_task, key) => {
        if (!pageIdSet.value.has(key) && !keptIds.has(key)) {
          rowCache.value.delete(key);
        }
      });
      pruneCanceling();
    } catch {
      // 请求层已统一提示（或被更新的请求取消，取消不算失败）
    } finally {
      if (seq === loadSeq) {
        loading.value = false;
      }
    }
  };

  /** 取消后的梯度复查：终态落库有短暂窗口，按 1s/3s/6s 复查刷新；超窗仍 running 则清标记（取消可能未生效） */
  const scheduleCancelRecheck = () => {
    [1000, 3000, 6000].forEach((delay) => {
      cancelRecheckTimers.push(window.setTimeout(() => loadData(), delay));
    });
    cancelRecheckTimers.push(
      window.setTimeout(() => {
        tableData.value.forEach((task) => {
          if (
            cancelingIds.value.has(String(task.id)) &&
            !isTaskFinished(task.status)
          ) {
            cancelingIds.value.delete(String(task.id));
          }
        });
      }, 8000)
    );
  };

  const search = () => {
    query.pageNum = 1;
    loadData();
  };

  /** 时间范围选择（毫秒时间戳）→ 查询条件 */
  const onRangeChange = (
    value: (string | number | Date | undefined)[] | undefined
  ) => {
    query.beginTime = value?.[0] ? Number(value[0]) : undefined;
    query.endTime = value?.[1] ? Number(value[1]) : undefined;
    search();
  };

  const resetQuery = () => {
    query.serverId = undefined;
    query.envId = undefined;
    query.status = undefined;
    query.triggerType = undefined;
    query.serviceName = '';
    query.beginTime = undefined;
    query.endTime = undefined;
    timeRange.value = [];
    search();
  };

  // ---------- 保存的筛选视图（localStorage 持久化，一键切换常用筛选组合） ----------
  const FILTER_VIEWS_KEY = 'dy-deploy-filter-views';
  /** 视图上限：与筛选视图下拉按钮的隐藏阈值共用一个数（防存储膨胀） */
  const FILTER_VIEWS_MAX = 20;
  interface FilterView {
    name: string;
    serverId?: Id;
    envId?: Id;
    status?: string;
    triggerType?: string;
    serviceName?: string;
    beginTime?: number;
    endTime?: number;
  }
  const {
    views: filterViews,
    upsert: upsertFilterView,
    remove: removeFilterView,
    pick: pickFilterView,
  } = useFilterViews<FilterView>({
    storageKey: FILTER_VIEWS_KEY,
    max: FILTER_VIEWS_MAX,
  });

  /** 选中视图后立即应用（select 不持有选中态，仅作为入口） */
  const onPickFilterView = (
    name: string | number | boolean | Record<string, any> | undefined
  ) => {
    const view = pickFilterView(name);
    if (!view) {
      return;
    }
    query.serverId = view.serverId;
    query.envId = view.envId;
    query.status = view.status;
    query.triggerType = view.triggerType;
    query.serviceName = view.serviceName || '';
    query.beginTime = view.beginTime;
    query.endTime = view.endTime;
    timeRange.value =
      view.beginTime && view.endTime ? [view.beginTime, view.endTime] : [];
    search();
  };

  const saveViewVisible = ref(false);
  const saveViewName = ref('');

  const openSaveView = () => {
    saveViewName.value = '';
    saveViewVisible.value = true;
  };

  /** 当前筛选条件的摘要（保存弹窗内回显，便于确认保存内容） */
  const filterViewSummary = computed(() => {
    const parts: string[] = [];
    const server = servers.value.find(
      (item) => String(item.id) === String(query.serverId)
    );
    if (server) {
      parts.push(`${t('deployList.colServer')}: ${server.name}`);
    }
    if (query.status) {
      const key = `deployList.status${query.status
        .charAt(0)
        .toUpperCase()}${query.status.slice(1)}`;
      parts.push(`${t('deployList.colStatus')}: ${t(key)}`);
    }
    if (query.triggerType) {
      const key = `deployList.trigger${query.triggerType
        .charAt(0)
        .toUpperCase()}${query.triggerType.slice(1)}`;
      parts.push(`${t('deployList.colTriggerType')}: ${t(key)}`);
    }
    if (query.serviceName) {
      parts.push(query.serviceName);
    }
    if (query.beginTime && query.endTime) {
      parts.push(
        `${dayjs(query.beginTime).format('MM-DD HH:mm')} ~ ${dayjs(
          query.endTime
        ).format('MM-DD HH:mm')}`
      );
    }
    return parts.length ? parts.join(' · ') : t('deployList.filterViewEmpty');
  });

  /** 保存当前筛选为命名视图（同名覆盖，上限由 useFilterViews 控制） */
  const confirmSaveView = () => {
    const name = saveViewName.value.trim();
    if (!name) {
      Message.warning(t('deployList.filterViewNameRequired'));
      return false;
    }
    upsertFilterView({
      name,
      serverId: query.serverId,
      envId: query.envId,
      status: query.status,
      triggerType: query.triggerType,
      serviceName: query.serviceName,
      beginTime: query.beginTime,
      endTime: query.endTime,
    });
    Message.success(t('deployList.filterViewSaved', { name }));
    return true;
  };

  const onPageChange = (page: number) => {
    query.pageNum = page;
    loadData();
  };

  /** 每页条数变更：arco 只发事件、不改 props，pageSize 必须由本组件接住，否则分页器这一项是死控件 */
  const onPageSizeChange = (size: number) => {
    query.pageSize = size;
    query.pageNum = 1;
    pagination.pageSize = size;
    pagination.current = 1;
    loadData();
  };

  // ---------- 日志抽屉（日志流、步骤视图与渲染窗口见 TaskLogDrawer） ----------
  const logsVisible = ref(false);
  const logTask = ref<TaskItem | null>(null);

  const openLogs = (record: TaskItem) => {
    logTask.value = record;
    logsVisible.value = true;
  };

  // ---------- 任务详情抽屉 ----------
  const detailVisible = ref(false);
  const detailTask = ref<TaskItem | null>(null);

  const openDetail = (record: TaskItem) => {
    detailTask.value = record;
    detailVisible.value = true;
  };

  /** 详情内点「日志」：关详情避免两层抽屉叠挡，直接打开日志抽屉 */
  const onDetailOpenLogs = (task: TaskItem) => {
    detailVisible.value = false;
    openLogs(task);
  };

  /**
   * 候选项加载：三个接口各自容错。
   * 早期用 Promise.all 聚合，任一接口失败（如权限不足、服务/环境接口异常）会把三个下拉一起置空，
   * 用户看到的是「服务凭空消失」而不是哪一步出错；现按结果分别落库，失败项保持原值不动
   */
  let optionsLoading = false;

  const loadOptions = async () => {
    // 页面挂载与打开弹窗共用本函数，重叠时丢弃后一次请求，避免旧响应覆盖新响应
    if (optionsLoading) {
      return;
    }
    optionsLoading = true;
    try {
      const [serverRes, serviceRes, envRes] = await Promise.allSettled([
        pageServers({ pageNum: 1, pageSize: 100, status: 1 }),
        listEnabledServices(),
        listEnvs(),
      ]);
      // 含平台本机内置记录：目标=本机时后端免 SSH 直接执行（构建/部署/预检均支持）
      if (serverRes.status === 'fulfilled') {
        servers.value = serverRes.value.data?.list || [];
      }
      if (serviceRes.status === 'fulfilled') {
        services.value = serviceRes.value.data || [];
      }
      if (envRes.status === 'fulfilled') {
        envOptions.value = envRes.value.data || [];
      }
      // rejection 不额外提示：请求层已按接口统一提示过
    } finally {
      optionsLoading = false;
    }
  };

  // ---------- 发起部署（表单、预检与生产二次确认见 CreateDeployModal） ----------
  const createVisible = ref(false);

  const openCreateModal = () => {
    createVisible.value = true;
    // 打开弹窗时重拉一次候选：在服务管理里新增/启用服务后回到本页，无需刷新浏览器即可看到新条目
    loadOptions();
  };

  /** 部署任务创建成功：刷新列表，并自动打开第一个任务的日志 */
  const onDeployed = (tasks: TaskItem[]) => {
    loadData();
    if (tasks.length > 0) {
      openLogs(tasks[0]);
    }
  };

  // ---------- 回滚（标签下拉与提交在弹窗组件内） ----------
  const rollbackVisible = ref(false);
  const rollbackTask = ref<TaskItem | null>(null);

  const openRollbackModal = (record: TaskItem) => {
    rollbackTask.value = record;
    rollbackVisible.value = true;
  };

  // ---------- 重试 / 审批 ----------
  const retryingIds = ref(new Set<string>());

  /**
   * 重试的确认与执行：列表行按钮与流水线图「从此步重试」共用同一条链路
   * （重试会新建任务并重新排队，属于有副作用的操作，先确认再执行）
   */
  const confirmRetry = (taskId: Id) => {
    const key = String(taskId);
    Modal.confirm({
      title: t('deployList.retryConfirmTitle'),
      content: t('deployList.retryConfirmContent', { id: taskId }),
      onOk: async () => {
        if (retryingIds.value.has(key)) {
          return;
        }
        retryingIds.value.add(key);
        try {
          const created = await retryTask(taskId);
          Message.success(t('deployList.retrySuccess'));
          loadData();
          if (created.data) {
            openLogs(created.data);
          }
        } catch {
          // 请求层已统一提示
        } finally {
          retryingIds.value.delete(key);
        }
      },
    });
  };

  const onRetry = (record: TaskItem) => confirmRetry(record.id);

  /** 流水线图 failed 节点的「从此步重试」（日志抽屉内触发）：与行按钮同一条确认链路 */
  const onGraphRetry = (taskId: Id) => confirmRetry(taskId);

  // ---------- 批量重试（仅对选中项中的失败任务生效） ----------
  const batchRetrying = ref(false);
  const selectedFailedTasks = computed(() =>
    selectedTasks.value.filter((task) => task.status === 'failed')
  );
  const selectedFailedCount = computed(() => selectedFailedTasks.value.length);

  const onBatchRetry = async () => {
    const targets = selectedFailedTasks.value;
    if (!targets.length || batchRetrying.value) {
      return;
    }
    batchRetrying.value = true;
    let ok = 0;
    try {
      // 逐个重试，单个失败不阻断其余
      for (const task of targets) {
        try {
          await retryTask(task.id);
          ok += 1;
        } catch {
          // 请求层已统一提示
        }
      }
      Message.success(t('deployList.batchRetrySuccess', { count: ok }));
      selectedKeys.value = [];
      loadData();
    } finally {
      batchRetrying.value = false;
    }
  };

  // ---------- 批量取消 / 批量审批 / 批量导出（后端逐个校验状态，返回成功/跳过计数） ----------
  const batchCanceling = ref(false);
  const batchApproving = ref(false);

  /** 选中项中可取消（未结束）的任务数 */
  const selectedCancellableTasks = computed(() =>
    selectedTasks.value.filter((task) => !isTaskFinished(task.status))
  );
  const selectedCancellableCount = computed(
    () => selectedCancellableTasks.value.length
  );

  /** 选中项中待审批的任务数 */
  const selectedApprovableTasks = computed(() =>
    selectedTasks.value.filter((task) => task.status === 'awaiting_approval')
  );
  const selectedApprovableCount = computed(
    () => selectedApprovableTasks.value.length
  );

  /** 汇总批量结果提示：全成功绿色，有跳过黄色并列出原因 */
  const reportBatch = (
    result: BatchResult | undefined,
    okKey: string,
    skipKey: string
  ) => {
    if (!result) {
      return;
    }
    if (result.skipped === 0) {
      Message.success(t(okKey, { count: result.success }));
      return;
    }
    const reasons = result.items
      .filter((item) => !item.ok && item.reason)
      .map((item) => `#${item.id}: ${item.reason}`);
    Message.warning(
      `${t(skipKey, { success: result.success, skipped: result.skipped })}${
        reasons.length ? `\n${reasons.join('\n')}` : ''
      }`
    );
  };

  const onBatchCancel = async () => {
    const ids = selectedCancellableTasks.value.map((task) => task.id);
    if (!ids.length || batchCanceling.value) {
      return;
    }
    batchCanceling.value = true;
    try {
      const res = await batchCancelTasks(ids);
      reportBatch(
        res.data,
        'deployList.batchCancelSuccess',
        'deployList.batchCancelPartial'
      );
      // 批量接口只返回计数，对选中未终态任务全部标记取消中，复查刷新后自动收敛
      ids.forEach((id) => cancelingIds.value.add(String(id)));
      selectedKeys.value = [];
      loadData();
      scheduleCancelRecheck();
    } catch {
      // 请求层已统一提示
    } finally {
      batchCanceling.value = false;
    }
  };

  const onBatchApprove = async () => {
    const ids = selectedApprovableTasks.value.map((task) => task.id);
    if (!ids.length || batchApproving.value) {
      return;
    }
    batchApproving.value = true;
    try {
      const res = await batchApproveTasks(ids);
      reportBatch(
        res.data,
        'deployList.batchApproveSuccess',
        'deployList.batchApprovePartial'
      );
      selectedKeys.value = [];
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      batchApproving.value = false;
    }
  };

  /** 导出选中任务为 CSV（纯前端，字段与列表列对齐） */
  const onBatchExport = () => {
    const rows = selectedTasks.value;
    if (!rows.length) {
      return;
    }
    const header = [
      'ID',
      'serverName',
      'serviceName',
      'action',
      'deployTag',
      'profile',
      'status',
      'triggerType',
      'triggerBy',
      'costMs',
      'createdAt',
      'endTime',
    ];
    const esc = (v: unknown) => {
      const s = v === null || v === undefined ? '' : String(v);
      return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
    };
    const lines = [header.join(',')];
    rows.forEach((task) => {
      lines.push(
        [
          task.id,
          task.serverName,
          task.serviceName,
          task.action,
          task.deployTag,
          task.profile,
          task.status,
          task.triggerType,
          task.triggerBy,
          task.costMs,
          task.createdAt,
          task.endTime,
        ]
          .map(esc)
          .join(',')
      );
    });
    // BOM 保证 Excel 打开中文不乱码
    const blob = new Blob([`\uFEFF${lines.join('\n')}`], {
      type: 'text/csv;charset=utf-8',
    });
    const url = window.URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `deploy_tasks_${dayjs().format('YYYYMMDDHHmmss')}.csv`;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    window.URL.revokeObjectURL(url);
    Message.success(t('deployList.batchExportSuccess', { count: rows.length }));
  };

  const approvingIds = ref(new Set<string>());

  const onApprove = async (record: TaskItem) => {
    const key = String(record.id);
    if (approvingIds.value.has(key) || batchApproving.value) {
      return;
    }
    approvingIds.value.add(key);
    try {
      const approved = await approveTask(record.id);
      Message.success(t('deployList.approveSuccess'));
      loadData();
      if (approved.data) {
        openLogs(approved.data);
      }
    } catch {
      // 请求层已统一提示
    } finally {
      approvingIds.value.delete(key);
    }
  };

  // ---------- 驳回（理由输入与提交在弹窗组件内） ----------
  const rejectVisible = ref(false);
  const rejectTaskItem = ref<TaskItem | null>(null);

  const openRejectModal = (record: TaskItem) => {
    rejectTaskItem.value = record;
    rejectVisible.value = true;
  };

  // ---------- 取消 ----------
  const onCancel = async (record: TaskItem) => {
    const key = String(record.id);
    // 先占位再请求：行立即进入"取消中"，重复点击被同一状态挡住
    if (cancelingIds.value.has(key)) {
      return;
    }
    cancelingIds.value.add(key);
    try {
      await cancelTask(record.id);
      // canceled 终态由执行线程收尾时落库，故行先显示"取消中"，由复查刷新收敛
      Message.success(t('deployList.cancelSuccess'));
      loadData();
      scheduleCancelRecheck();
    } catch {
      cancelingIds.value.delete(key);
      // 请求层已统一提示
    }
  };

  // ---------- 任务对比（选中恰好 2 项，字段级 diff 由弹窗自行拉详情） ----------
  const compareVisible = ref(false);

  const openCompare = () => {
    if (selectedKeys.value.length === 2) {
      compareVisible.value = true;
    }
  };

  // 轮询刷新进行中任务的状态：统一走 usePolling（页面隐藏自动停、卸载自动清、慢响应不叠加）
  let pollTick = 0;
  const listPolling = usePolling(
    () => {
      const hasActive = tableData.value.some(
        (task) => task.status === 'pending' || task.status === 'running'
      );
      if (!hasActive) {
        return;
      }
      // 日志抽屉打开时降频（每 4 轮一次）而非一刀切停刷：行状态不再陈旧，也避免与日志渲染抢主线程
      pollTick += 1;
      if (logsVisible.value && pollTick % 4 !== 0) {
        return;
      }
      loadData(true);
    },
    { intervalMs: ACTIVE_TASK_REFRESH_INTERVAL_MS }
  );

  // 深链：通知中心点击某任务时携带 taskId，加载其详情并自动打开日志抽屉
  const applyDeepLink = async () => {
    // taskId 为 19 位雪花 ID，必须保持字符串，Number() 会丢精度导致查无此任务
    const taskId = route.query.taskId ? String(route.query.taskId) : '';
    if (!taskId) {
      return;
    }
    try {
      const res = await getTaskDetail(taskId);
      if (res.data) {
        openLogs(res.data);
      }
    } catch {
      // 请求层已统一提示
    }
  };

  // ---------- 新手引导（driver.js，首次进入自动播放，工具栏可重放） ----------
  const tourBtnText = (): TourBtnText => ({
    next: t('tour.next'),
    prev: t('tour.prev'),
    done: t('tour.done'),
  });

  const buildTourSteps = (): TourStep[] => [
    {
      popover: {
        title: t('deployList.tourWelcomeTitle'),
        description: t('deployList.tourWelcomeDesc'),
      },
    },
    {
      element: '[data-tour="deploy-create"]',
      popover: {
        title: t('deployList.tourCreateTitle'),
        description: t('deployList.tourCreateDesc'),
      },
    },
    {
      element: '[data-tour="deploy-filter-view"]',
      popover: {
        title: t('deployList.tourFilterTitle'),
        description: t('deployList.tourFilterDesc'),
      },
    },
    {
      popover: {
        title: t('deployList.tourEndTitle'),
        description: t('deployList.tourEndDesc'),
      },
    },
  ];

  const startDeployTour = (force = false) => {
    startTour('deploy', buildTourSteps(), tourBtnText(), force);
  };

  const onTourReplay = () => startDeployTour(true);

  onMounted(() => {
    loadData();
    loadOptions();
    applyDeepLink();
    // 命令面板“发起部署”深链：action=create 时直接打开创建弹窗
    if (route.query.action === 'create') {
      openCreateModal();
    }
    // 首次进入延迟启动引导（深链场景下跳过，避免打断操作）
    if (!route.query.taskId && route.query.action !== 'create') {
      window.setTimeout(() => startDeployTour(), 800);
    }
    listPolling.start();
  });

  onUnmounted(() => {
    cancelRecheckTimers.forEach((timer) => window.clearTimeout(timer));
    cancelRecheckTimers = [];
    // 日志流与列表轮询的清理由 useLogStream / usePolling 的卸载钩子自动完成
  });
</script>

<style scoped lang="less">
  .deploy-list {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    // 筛选视图下拉选项：名称占满，删除图标靠右
    :deep(.filter-view-option) {
      display: flex;
      gap: 8px;
      align-items: center;
      justify-content: space-between;

      .filter-view-name {
        overflow: hidden;
        white-space: nowrap;
        text-overflow: ellipsis;
      }

      .arco-icon-close {
        flex-shrink: 0;
        color: var(--color-text-3);

        &:hover {
          color: rgb(var(--red-6));
        }
      }
    }

    .filter-view-summary {
      padding: 8px 12px;
      color: var(--color-text-3);
      font-size: 12px;
      word-break: break-all;
      background-color: var(--color-fill-1);
      border-radius: 4px;
    }

    .batch-bar {
      display: flex;
      align-items: center;
      margin-top: 12px;
      padding: 8px 12px;
      color: var(--color-text-2);
      font-size: 13px;
      background-color: var(--color-fill-1);
      border: 1px solid var(--color-border-2);
      border-radius: 4px;
    }

    :deep(.arco-table-th) {
      background-color: var(--color-fill-1);
    }
  }

  // 状态列行内迷你进度：运行中任务免点击看进度
  .row-progress {
    display: flex;
    gap: 6px;
    align-items: center;
    margin-top: 4px;

    .row-progress-bar {
      width: 72px;
    }

    .row-progress-text {
      max-width: 140px;
      overflow: hidden;
      color: var(--color-text-3);
      font-size: 12px;
      white-space: nowrap;
      text-overflow: ellipsis;
    }
  }
</style>
