<template>
  <div class="trigger-list">
    <a-card class="general-card" :title="t('triggerList.title')">
      <a-tabs v-model:active-key="activeTab">
        <!-- 触发器配置 -->
        <a-tab-pane key="schedules" :title="t('triggerList.tabSchedules')">
          <a-table
            :data="schedules"
            :loading="schedulesLoading"
            :pagination="false"
            :scroll="{ x: 1000 }"
            row-key="serviceId"
          >
            <template #columns>
              <a-table-column :title="t('triggerList.colService')" :width="200">
                <template #cell="{ record }">
                  {{ record.displayName || record.serviceName }}
                </template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colTriggerType')"
                :width="200"
              >
                <template #cell="{ record }">
                  <a-space wrap>
                    <a-tag v-if="record.webhookEnabled === 1" color="arcoblue">
                      {{ t('triggerList.webhook') }}
                    </a-tag>
                    <a-tag v-if="record.cronEnabled === 1" color="purple">
                      {{ t('triggerList.cron') }}
                    </a-tag>
                  </a-space>
                  <div v-if="record.webhookEnabled === 1" class="sub-line">
                    {{ t('triggerList.branchRule') }}:
                    {{ record.webhookBranch || t('triggerList.allBranch') }}
                  </div>
                </template>
              </a-table-column>
              <a-table-column :title="t('triggerList.colCron')" :width="160">
                <template #cell="{ record }">
                  <span v-if="record.cronEnabled === 1">{{
                    record.cronExpression || '-'
                  }}</span>
                  <span v-else>-</span>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colNextFire')"
                :width="180"
              >
                <template #cell="{ record }">
                  <span v-if="record.nextFireTime">{{
                    record.nextFireTime
                  }}</span>
                  <span v-else class="muted">{{
                    t('triggerList.noNext')
                  }}</span>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colLastResult')"
                :width="110"
                align="center"
              >
                <template #cell="{ record }">
                  <StatusTag
                    v-if="record.lastResult"
                    kind="task"
                    :value="record.lastResult"
                    :label="resultLabel(record.lastResult)"
                  />
                  <span v-else>-</span>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colLastTriggerAt')"
                data-index="lastTriggerAt"
                :width="180"
              >
                <template #cell="{ record }">{{
                  record.lastTriggerAt || '-'
                }}</template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colOperation')"
                :width="120"
                :fixed="'right'"
                align="center"
              >
                <template #cell="{ record }">
                  <a-button
                    v-permission="['trigger:fire']"
                    size="mini"
                    type="text"
                    :disabled="record.status !== 1"
                    @click="openFire(record)"
                  >
                    {{ t('triggerList.fire') }}
                  </a-button>
                </template>
              </a-table-column>
            </template>
            <template #empty>
              <EmptyState
                :title="t('triggerList.schedulesEmpty')"
                :description="t('triggerList.schedulesEmptyDesc')"
              />
            </template>
          </a-table>
        </a-tab-pane>

        <!-- 触发历史 -->
        <a-tab-pane key="history" :title="t('triggerList.tabHistory')">
          <div class="filter-bar">
            <a-input
              v-model="query.serviceName"
              :placeholder="t('triggerList.servicePlaceholder')"
              allow-clear
              style="width: 200px"
              @clear="search"
              @press-enter="search"
            />
            <a-select
              v-model="query.source"
              :placeholder="t('triggerList.sourcePlaceholder')"
              allow-clear
              style="width: 140px"
              @change="search"
            >
              <a-option value="webhook">{{
                t('triggerList.sourceWebhook')
              }}</a-option>
              <a-option value="cron">{{
                t('triggerList.sourceCron')
              }}</a-option>
              <a-option value="manual">{{
                t('triggerList.sourceManual')
              }}</a-option>
            </a-select>
            <a-select
              v-model="query.result"
              :placeholder="t('triggerList.resultPlaceholder')"
              allow-clear
              style="width: 140px"
              @change="search"
            >
              <a-option value="success">{{
                t('triggerList.resultSuccess')
              }}</a-option>
              <a-option value="skipped">{{
                t('triggerList.resultSkipped')
              }}</a-option>
              <a-option value="failed">{{
                t('triggerList.resultFailed')
              }}</a-option>
            </a-select>
            <a-range-picker
              v-model="timeRange"
              show-time
              value-format="timestamp"
              style="width: 340px"
              @change="onRangeChange"
            />
            <a-button type="primary" @click="search">
              <template #icon><icon-search /></template>
              {{ t('triggerList.search') }}
            </a-button>
            <a-button @click="resetQuery">
              <template #icon><icon-refresh /></template>
              {{ t('triggerList.reset') }}
            </a-button>
          </div>

          <a-table
            :data="logs"
            :loading="historyLoading"
            :pagination="pagination"
            :scroll="{ x: 1200 }"
            row-key="id"
            @page-change="onPageChange"
            @page-size-change="onPageSizeChange"
          >
            <template #columns>
              <a-table-column
                :title="t('triggerList.colSource')"
                :width="100"
                align="center"
              >
                <template #cell="{ record }">
                  <a-tag :color="sourceColor(record.source)">{{
                    sourceLabel(record.source)
                  }}</a-tag>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colService')"
                data-index="serviceName"
                :width="180"
              />
              <a-table-column :title="t('triggerList.colBranch')" :width="140">
                <template #cell="{ record }">{{
                  record.branch || '-'
                }}</template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colMessage')"
                data-index="message"
                ellipsis
                tooltip
              />
              <a-table-column
                :title="t('triggerList.colTask')"
                :width="130"
                align="center"
              >
                <template #cell="{ record }">
                  <a-link v-if="record.taskId" @click="viewTask(record.taskId)">
                    #{{ record.taskId }}
                  </a-link>
                  <span v-else>-</span>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colTriggerBy')"
                :width="140"
              >
                <template #cell="{ record }">{{
                  record.triggerBy || '-'
                }}</template>
              </a-table-column>
              <a-table-column
                :title="t('triggerList.colCreatedAt')"
                data-index="createdAt"
                :width="180"
              />
            </template>
            <template #empty>
              <EmptyState
                :title="t('triggerList.historyEmpty')"
                :description="t('triggerList.historyEmptyDesc')"
              />
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <!-- 手动触发弹窗 -->
    <a-modal
      v-model:visible="fireVisible"
      :title="t('triggerList.fireTitle')"
      :ok-loading="firing"
      :ok-text="t('triggerList.fireConfirm')"
      :cancel-text="t('triggerList.fireCancel')"
      unmount-on-close
      @ok="onFire"
    >
      <a-form :model="fireForm" layout="vertical">
        <a-form-item field="serviceName" :label="t('triggerList.fireService')">
          <a-input :model-value="fireForm.serviceName" disabled />
        </a-form-item>
        <a-form-item field="deployTag" :label="t('triggerList.fireTag')">
          <a-input
            v-model="fireForm.deployTag"
            :max-length="128"
            :placeholder="t('triggerList.fireTagPlaceholder')"
          />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { useRouter } from 'vue-router';
  import { Message } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import {
    pageTriggerLogs,
    fetchTriggerSchedules,
    fireTrigger,
    type TriggerLogItem,
    type TriggerSchedule,
  } from '@/api/trigger';
  import EmptyState from '@/components/empty-state/index.vue';
  import StatusTag from '@/components/status-tag/index.vue';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const router = useRouter();

  const activeTab = ref('schedules');
  const schedulesLoading = ref(false);
  const historyLoading = ref(false);
  const schedules = ref<TriggerSchedule[]>([]);
  const logs = ref<TriggerLogItem[]>([]);

  const query = reactive({
    serviceName: '',
    source: undefined as string | undefined,
    result: undefined as string | undefined,
    beginTime: undefined as number | undefined,
    endTime: undefined as number | undefined,
    pageNum: 1,
    pageSize: 10,
  });
  const timeRange = ref<(string | number | Date)[]>([]);
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  const fireVisible = ref(false);
  const firing = ref(false);
  const fireForm = reactive({
    serviceId: 0 as Id,
    serviceName: '',
    deployTag: '',
  });

  const resultLabel = (result: string) => {
    if (result === 'success') {
      return t('triggerList.resultSuccess');
    }
    if (result === 'skipped') {
      return t('triggerList.resultSkipped');
    }
    return t('triggerList.resultFailed');
  };
  const sourceLabel = (source: string) => {
    if (source === 'webhook') {
      return t('triggerList.sourceWebhook');
    }
    if (source === 'cron') {
      return t('triggerList.sourceCron');
    }
    return t('triggerList.sourceManual');
  };
  const sourceColor = (source: string) => {
    if (source === 'webhook') {
      return 'arcoblue';
    }
    if (source === 'cron') {
      return 'purple';
    }
    return 'cyan';
  };

  const loadSchedules = async () => {
    schedulesLoading.value = true;
    try {
      const res = await fetchTriggerSchedules();
      schedules.value = res.data || [];
    } catch {
      // 请求层已统一提示
    } finally {
      schedulesLoading.value = false;
    }
  };

  const loadHistory = async () => {
    historyLoading.value = true;
    try {
      const res = await pageTriggerLogs({ ...query });
      logs.value = res.data?.list || [];
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      historyLoading.value = false;
    }
  };

  const search = () => {
    query.pageNum = 1;
    loadHistory();
  };

  const resetQuery = () => {
    query.serviceName = '';
    query.source = undefined;
    query.result = undefined;
    query.beginTime = undefined;
    query.endTime = undefined;
    timeRange.value = [];
    query.pageNum = 1;
    loadHistory();
  };

  const onRangeChange = (value: unknown) => {
    const arr = value as (string | number | Date)[] | undefined;
    query.beginTime = arr?.[0] ? Number(arr[0]) : undefined;
    query.endTime = arr?.[1] ? Number(arr[1]) : undefined;
    search();
  };

  const onPageChange = (page: number) => {
    query.pageNum = page;
    loadHistory();
  };

  /** 每页条数变更：arco 只发事件、不改 props，pageSize 必须由本组件接住，否则分页器这一项是死控件 */
  const onPageSizeChange = (size: number) => {
    query.pageSize = size;
    query.pageNum = 1;
    pagination.pageSize = size;
    pagination.current = 1;
    loadHistory();
  };

  const openFire = (record: TriggerSchedule) => {
    fireForm.serviceId = record.serviceId;
    fireForm.serviceName = record.displayName || record.serviceName;
    fireForm.deployTag = '';
    fireVisible.value = true;
  };

  const onFire = async () => {
    if (!fireForm.serviceId || firing.value) {
      return false;
    }
    firing.value = true;
    try {
      const res = await fireTrigger(
        fireForm.serviceId,
        fireForm.deployTag || undefined
      );
      if (res.data?.result === 'skipped') {
        Message.warning(t('triggerList.fireSkipped'));
      } else {
        Message.success(t('triggerList.fireSuccess'));
      }
      fireVisible.value = false;
      loadSchedules();
      if (activeTab.value === 'history') {
        loadHistory();
      }
    } catch {
      // 请求层已统一提示
    } finally {
      firing.value = false;
    }
    return true;
  };

  const viewTask = (taskId: Id) => {
    router.push({ name: 'deployList', query: { taskId: String(taskId) } });
  };

  onMounted(() => {
    loadSchedules();
    loadHistory();
  });
</script>

<style scoped lang="less">
  .trigger-list {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    .sub-line {
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }

    .muted {
      color: var(--color-text-3);
    }

    :deep(.arco-table-th) {
      background-color: var(--color-fill-1);
    }
  }
</style>
