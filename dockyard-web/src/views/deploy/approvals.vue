<template>
  <div class="container">
    <a-card :bordered="false" class="general-card">
      <template #title>
        <div class="page-header">
          <span class="page-title">{{ t('deployList.approvalCenter') }}</span>
          <a-badge
            :count="pagination.total"
            :max-count="99"
            :offset="[4, -2]"
          />
        </div>
      </template>
      <template #extra>
        <a-space>
          <a-popconfirm
            v-permission="['deploy:approve']"
            :content="
              t('deployList.batchApproveConfirm', {
                count: selectedApprovableCount,
              })
            "
            @ok="onBatchApprove"
          >
            <a-button
              type="primary"
              status="success"
              :disabled="selectedApprovableCount === 0"
              :loading="batchApproving"
            >
              <template #icon><icon-check-circle /></template>
              {{ t('deployList.batchApprove') }}
            </a-button>
          </a-popconfirm>
          <a-button @click="loadData()">
            <template #icon><icon-refresh /></template>
            {{ t('layout.notice.refresh') }}
          </a-button>
        </a-space>
      </template>
      <div class="page-desc">{{ t('deployList.approvalDesc') }}</div>

      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :bordered="{ cell: true }"
        row-key="id"
        size="medium"
        :row-selection="{ type: 'checkbox', showCheckedAll: true, width: 40 }"
        v-model:selected-keys="selectedKeys"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            title="#"
            data-index="id"
            :width="80"
            align="center"
          />
          <a-table-column
            :title="t('deployList.colService')"
            data-index="serviceName"
            :width="160"
            ellipsis
            tooltip
          />
          <a-table-column
            :title="t('deployList.colServer')"
            data-index="serverName"
            :width="140"
            ellipsis
            tooltip
          />
          <a-table-column :title="t('deployList.colEnv')" :width="110">
            <template #cell="{ record }">
              <a-tag v-if="record.envName" size="small" color="arcoblue">{{
                record.envName
              }}</a-tag>
              <span v-else>-</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('deployList.colAction')"
            data-index="action"
            :width="90"
            align="center"
          />
          <a-table-column
            :title="t('deployList.colTag')"
            data-index="deployTag"
            :width="120"
            ellipsis
            tooltip
          />
          <a-table-column
            :title="t('deployList.colTriggerBy')"
            data-index="triggerBy"
            :width="110"
            ellipsis
            tooltip
          />
          <a-table-column
            :title="t('deployList.colCreatedAt')"
            data-index="createdAt"
            :width="170"
          />
          <a-table-column
            :title="t('deployList.colOperation')"
            :width="140"
            align="center"
            fixed="right"
          >
            <template #cell="{ record }">
              <a-space>
                <a-button
                  v-permission="['deploy:approve']"
                  size="mini"
                  type="text"
                  status="success"
                  :loading="approvingIds.has(String(record.id))"
                  :disabled="batchApproving"
                  @click="onApprove(record)"
                >
                  {{ t('deployList.approve') }}
                </a-button>
                <a-button
                  v-permission="['deploy:approve']"
                  size="mini"
                  type="text"
                  status="danger"
                  @click="openRejectModal(record)"
                >
                  {{ t('deployList.reject') }}
                </a-button>
              </a-space>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('deployList.approvalEmpty')"
            :description="t('deployList.approvalEmptyDesc')"
          />
        </template>
      </a-table>

      <div v-if="selectedKeys.length > 0" class="batch-bar">
        <a-space>
          <span>{{
            t('deployList.selected', { count: selectedKeys.length })
          }}</span>
          <a-tag v-if="selectedOffPageCount > 0" size="small" color="gray">
            {{ t('deployList.selectedAcrossPages') }}
          </a-tag>
          <a-button size="mini" type="text" @click="selectedKeys = []">
            {{ t('deployList.clearSelection') }}
          </a-button>
        </a-space>
      </div>
    </a-card>

    <!-- 驳回对话框 -->
    <a-modal
      v-model:visible="rejectVisible"
      :title="t('deployList.rejectTitle')"
      :width="460"
      :mask-closable="false"
      unmount-on-close
      @before-ok="onRejectSubmit"
    >
      <a-form :model="rejectForm" layout="vertical">
        <a-form-item field="reason" :label="t('deployList.rejectReason')">
          <a-input v-model="rejectForm.reason" :max-length="200" allow-clear />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script lang="ts" setup>
  import { computed, onMounted, ref, reactive } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import { BADGE_POLL_INTERVAL_MS } from '@/constants';
  import { usePolling } from '@/hooks/use-polling';
  import type { Id } from '@/api/id';
  import {
    pageTasks,
    approveTask,
    rejectTask,
    batchApproveTasks,
    type TaskItem,
  } from '@/api/deploy';

  const { t } = useI18n();
  const loading = ref(false);
  const tableData = ref<TaskItem[]>([]);
  const selectedKeys = ref<Id[]>([]);
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  /**
   * 已加载过的待审批任务全集（字符串键）。
   * 勾选是跨页保留的，而 selectedKeys 只有 ID，批量审批需要任务状态才能过滤掉非待审批项，
   * 因此按 ID 缓存住每一页拉到的行；未在当页、也未勾选的条目在下次加载时回收。
   */
  const seenTasks = ref(new Map<string, TaskItem>());

  const selectedTasks = computed(() =>
    selectedKeys.value
      .map((key) => seenTasks.value.get(String(key)))
      .filter((task): task is TaskItem => !!task)
  );

  /** 选中项中待审批的任务数 */
  const selectedApprovable = computed(() =>
    selectedTasks.value.filter((task) => task.status === 'awaiting_approval')
  );
  const selectedApprovableCount = computed(
    () => selectedApprovable.value.length
  );

  /** 勾选中不在当前页的条数：>0 时才提示"翻页后仍保留"，避免同页勾选也显示无关提示 */
  const pageIdSet = computed(
    () => new Set(tableData.value.map((task) => String(task.id)))
  );
  const selectedOffPageCount = computed(
    () =>
      selectedKeys.value.filter((key) => !pageIdSet.value.has(String(key)))
        .length
  );

  /** 拉取待审批任务（awaiting_approval 状态，最近在前）；silent=轮询静默，不闪表格 loading 也不逐条弹错 */
  const loadData = async (silent = false) => {
    if (!silent) {
      loading.value = true;
    }
    try {
      const { data } = await pageTasks(
        {
          status: 'awaiting_approval',
          pageNum: pagination.current,
          pageSize: pagination.pageSize,
        },
        {
          requestKey: 'deploy-approvals-page',
          customConfig: { showError: !silent },
        }
      );
      const list = data?.list || [];
      tableData.value = list;
      pagination.total = data?.total || 0;

      list.forEach((task) => seenTasks.value.set(String(task.id), task));
      const pageIds = new Set(list.map((task) => String(task.id)));
      const keptIds = new Set(selectedKeys.value.map((key) => String(key)));
      seenTasks.value.forEach((_task, key) => {
        if (!pageIds.has(key) && !keptIds.has(key)) {
          seenTasks.value.delete(key);
        }
      });
    } finally {
      if (!silent) {
        loading.value = false;
      }
    }
  };

  const onPageChange = (page: number) => {
    pagination.current = page;
    loadData();
  };

  /** 每页条数变更：arco 只发事件、不改 props，pageSize 必须由本组件接住，否则分页器这一项是死控件 */
  const onPageSizeChange = (size: number) => {
    pagination.pageSize = size;
    pagination.current = 1;
    loadData();
  };

  // 30 秒轮询，保持数量红点与列表新鲜（页面隐藏自动停、卸载自动清理）
  const polling = usePolling(
    () =>
      loadData(true).catch(() => {
        /* 错误已在请求层聚合提示 */
      }),
    {
      intervalMs: BADGE_POLL_INTERVAL_MS,
    }
  );

  /** 行内审批去重：同一条任务在请求返回前不可再次触发，避免连点产生两次审批 */
  const approvingIds = ref(new Set<string>());
  const batchApproving = ref(false);

  const forget = (ids: Id[]) => {
    ids.forEach((id) => {
      const key = String(id);
      seenTasks.value.delete(key);
      approvingIds.value.delete(key);
    });
    selectedKeys.value = selectedKeys.value.filter(
      (key) => !ids.some((id) => String(id) === String(key))
    );
  };

  const onApprove = async (record: TaskItem) => {
    const key = String(record.id);
    if (approvingIds.value.has(key) || batchApproving.value) {
      return;
    }
    approvingIds.value.add(key);
    try {
      await approveTask(record.id);
      Message.success(t('deployList.approveSuccess'));
      forget([record.id]);
      loadData(true);
    } catch {
      // 请求层已统一提示
    } finally {
      approvingIds.value.delete(key);
    }
  };

  const onBatchApprove = async () => {
    const ids = selectedApprovable.value.map((task) => task.id);
    if (!ids.length) {
      return;
    }
    batchApproving.value = true;
    try {
      const { data } = await batchApproveTasks(ids);
      if (data && data.skipped > 0) {
        Message.warning(
          t('deployList.batchApprovePartial', {
            success: data.success,
            skipped: data.skipped,
          })
        );
      } else {
        Message.success(
          t('deployList.batchApproveSuccess', { count: ids.length })
        );
      }
      forget(ids);
      loadData(true);
    } catch {
      // 请求层已统一提示
    } finally {
      batchApproving.value = false;
    }
  };

  const rejectVisible = ref(false);
  const rejecting = ref(false);
  const rejectForm = reactive({ id: 0 as Id, serviceName: '', reason: '' });

  const openRejectModal = (record: TaskItem) => {
    rejectForm.id = record.id;
    rejectForm.serviceName = record.serviceName;
    rejectForm.reason = '';
    rejectVisible.value = true;
  };

  const onRejectSubmit = async () => {
    if (rejecting.value) {
      return false;
    }
    rejecting.value = true;
    try {
      await rejectTask(rejectForm.id, rejectForm.reason || undefined);
      Message.success(t('deployList.rejectSuccess'));
      forget([rejectForm.id]);
      loadData(true);
      return true;
    } catch {
      return false;
    } finally {
      rejecting.value = false;
    }
  };

  const onSearch = () => {
    pagination.current = 1;
    loadData();
  };

  onMounted(() => {
    onSearch();
    polling.start();
  });
  // 轮询清理由 usePolling 卸载钩子完成
</script>

<style scoped lang="less">
  .page-header {
    display: flex;
    gap: 10px;
    align-items: center;
  }

  .page-title {
    font-weight: 500;
    font-size: 16px;
  }

  .page-desc {
    margin-bottom: 16px;
    color: var(--color-text-3);
    font-size: 13px;
    line-height: 1.6;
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
</style>
