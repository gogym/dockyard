<template>
  <div class="audit-list">
    <a-card class="general-card" :title="t('auditList.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-select
          v-model="query.action"
          :placeholder="t('auditList.actionPlaceholder')"
          allow-clear
          style="width: 200px"
          @change="search"
        >
          <a-optgroup
            v-for="group in actionGroups"
            :key="group.label"
            :label="group.label"
          >
            <a-option v-for="act in group.actions" :key="act" :value="act">
              {{ actionLabel(act) }}
            </a-option>
          </a-optgroup>
        </a-select>
        <a-select
          v-model="query.targetType"
          :placeholder="t('auditList.targetTypePlaceholder')"
          allow-clear
          style="width: 160px"
          @change="search"
        >
          <a-option v-for="type in targetTypeOptions" :key="type" :value="type">
            {{ targetTypeLabel(type) }}
          </a-option>
        </a-select>
        <a-input
          v-model="query.operator"
          :placeholder="t('auditList.operatorPlaceholder')"
          allow-clear
          style="width: 180px"
          @clear="search"
          @press-enter="search"
        />
        <a-range-picker
          v-model="timeRange"
          show-time
          value-format="timestamp"
          :placeholder="[t('auditList.beginTime'), t('auditList.endTime')]"
          style="width: 340px"
          @change="onRangeChange"
        />
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('auditList.search') }}
        </a-button>
        <a-button @click="resetQuery">{{ t('common.reset') }}</a-button>
        <a-button
          v-permission="['audit:export']"
          type="outline"
          :loading="exporting"
          @click="onExport"
        >
          <template #icon><icon-download /></template>
          {{ t('auditList.export') }}
        </a-button>
      </div>

      <!-- 表格 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :scroll="{ x: 1080 }"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            :title="t('auditList.colAction')"
            :width="170"
            align="center"
          >
            <template #cell="{ record }">
              <div class="action-cell">
                <a-tag
                  :color="ACTION_COLORS[record.action] || 'gray'"
                  size="small"
                >
                  {{ actionLabel(record.action) }}
                </a-tag>
                <a-tag
                  v-if="record.status === 'failed'"
                  color="red"
                  size="small"
                >
                  {{ t('auditList.statusFailed') }}
                </a-tag>
              </div>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('auditList.colTarget')"
            :width="220"
            align="center"
          >
            <template #cell="{ record }">
              <div class="target-cell">
                <span class="target-type">{{
                  targetTypeLabel(record.targetType)
                }}</span>
                <span
                  v-if="record.targetName"
                  class="target-name"
                  :title="record.targetName"
                >
                  {{ record.targetName }}
                </span>
                <span v-if="record.targetId" class="target-id"
                  >#{{ record.targetId }}</span
                >
              </div>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('auditList.colDetail')"
            data-index="detail"
            ellipsis
            tooltip
            align="center"
          />
          <a-table-column
            :title="t('auditList.colOperator')"
            :width="150"
            align="center"
          >
            <template #cell="{ record }">
              <div class="operator-cell">
                <a-avatar
                  :size="22"
                  :style="{ backgroundColor: operatorColor(record.operator) }"
                >
                  {{ operatorInitial(record.operator) }}
                </a-avatar>
                <span class="operator-name">{{ record.operator || '-' }}</span>
              </div>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('auditList.colOperatorIp')"
            :width="140"
            align="center"
          >
            <template #cell="{ record }">
              <span class="ip-cell">{{ record.operatorIp || '-' }}</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('auditList.colCreatedAt')"
            :width="180"
            align="center"
          >
            <template #cell="{ record }">
              <div class="time-cell">
                <span>{{ record.createdAt }}</span>
                <span
                  v-if="relativeTime(record.createdAt)"
                  class="time-relative"
                >
                  {{ relativeTime(record.createdAt) }}
                </span>
              </div>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('common.operation')"
            :width="100"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <a-button size="mini" type="text" @click="openDetail(record)">
                {{ t('common.detail') }}
              </a-button>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('auditList.emptyTitle')"
            :description="t('auditList.emptyDesc')"
          />
        </template>
      </a-table>
    </a-card>

    <!-- 审计详情抽屉 -->
    <a-drawer
      v-model:visible="detailVisible"
      :title="t('auditList.detailTitle')"
      :width="520"
      :footer="false"
      unmount-on-close
    >
      <template v-if="current">
        <div class="detail-header">
          <a-tag :color="ACTION_COLORS[current.action] || 'gray'">
            {{ actionLabel(current.action) }}
          </a-tag>
          <span class="detail-time">{{ current.createdAt }}</span>
        </div>

        <a-descriptions :column="1" bordered size="medium" class="detail-desc">
          <a-descriptions-item :label="t('auditList.colTarget')">
            {{ targetTypeLabel(current.targetType) }}
            <template v-if="current.targetName">
              · {{ current.targetName }}</template
            >
            <span v-if="current.targetId" class="target-id"
              >#{{ current.targetId }}</span
            >
          </a-descriptions-item>
          <a-descriptions-item :label="t('auditList.colOperator')">
            {{ current.operator || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('auditList.colOperatorIp')">
            {{ current.operatorIp || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('auditList.colCreatedAt')">
            {{ current.createdAt }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('auditList.colStatus')">
            <a-tag
              :color="current.status === 'failed' ? 'red' : 'green'"
              size="small"
            >
              {{
                current.status === 'failed'
                  ? t('auditList.statusFailed')
                  : t('auditList.statusSuccess')
              }}
            </a-tag>
            <span v-if="current.errorMsg" class="error-msg">{{
              current.errorMsg
            }}</span>
          </a-descriptions-item>
          <a-descriptions-item
            v-if="current.requestUri"
            :label="t('auditList.colRequest')"
          >
            <span class="ip-cell">{{ requestLabel(current) }}</span>
            <span
              v-if="typeof current.durationMs === 'number'"
              class="duration-text"
            >
              {{ t('auditList.duration', { n: current.durationMs }) }}
            </span>
          </a-descriptions-item>
          <a-descriptions-item
            v-if="current.instanceId"
            :label="t('auditList.colInstance')"
          >
            <span class="ip-cell">{{ current.instanceId }}</span>
          </a-descriptions-item>
        </a-descriptions>

        <div class="detail-section-title">{{ t('auditList.colDetail') }}</div>
        <div class="detail-content">
          <pre v-if="formattedDetail" class="detail-pre">{{
            formattedDetail
          }}</pre>
          <span v-else class="detail-empty">{{ t('auditList.noDetail') }}</span>
        </div>
        <a-button
          v-if="formattedDetail"
          type="outline"
          size="small"
          @click="copyDetail"
        >
          <template #icon><icon-copy /></template>
          {{ t('auditList.copyDetail') }}
        </a-button>

        <!-- 变更前后快照：仅后端埋点处已现成持有旧值时才有内容 -->
        <template v-if="current.beforeSnapshot || current.afterSnapshot">
          <div class="detail-section-title">{{
            t('auditList.snapshotTitle')
          }}</div>
          <div class="detail-content">
            <pre class="detail-pre"
              >{{ t('auditList.snapshotBefore') }}: {{
                current.beforeSnapshot || '-'
              }}
{{ t('auditList.snapshotAfter') }}: {{ current.afterSnapshot || '-' }}</pre
            >
          </div>
        </template>
      </template>
    </a-drawer>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import useQueryPersist from '@/hooks/query-persist';
  import { Message } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import { pageAudits, exportAudits, type AuditItem } from '@/api/audit';
  import { hashColor } from '@/utils';
  import { copyToClipboard } from '@/utils/clipboard';
  import EmptyState from '@/components/empty-state/index.vue';

  const { t } = useI18n();
  const loading = ref(false);
  const tableData = ref<AuditItem[]>([]);
  const detailVisible = ref(false);
  const current = ref<AuditItem | null>(null);

  // 与后端 AuditService.ACTION_CATEGORIES 登记表一致（后端只分类不过滤，未登记动作原样入库并原样展示）
  // 色板与部署页 StatusTag 语义色对齐
  // （task_create=手动触发 arcoblue / task_rollback=回滚 orange / task_retry=重试 cyan /
  //   task_approve=成功 green / task_reject=失败 red；删除类 red，保存类 blue）
  const ACTION_COLORS: Record<string, string> = {
    task_create: 'arcoblue',
    task_rollback: 'orange',
    task_retry: 'cyan',
    task_approve: 'green',
    task_batch_approve: 'green',
    task_reject: 'red',
    task_cancel: 'red',
    task_batch_cancel: 'red',
    task_promote: 'purple',
    disk_cleanup: 'purple',
    service_save: 'blue',
    service_copy: 'green',
    service_delete: 'red',
    service_cron_run: 'cyan',
    service_env_save: 'blue',
    env_save: 'blue',
    env_delete: 'red',
    toolchain_save: 'blue',
    toolchain_reprobe: 'green',
    toolchain_reprobe_all: 'cyan',
    toolchain_delete: 'red',
    credential_save: 'blue',
    credential_delete: 'red',
    server_save: 'blue',
    server_delete: 'red',
    server_test_ssh: 'cyan',
    server_test_ssh_params: 'orange',
    role_save: 'blue',
    role_delete: 'red',
    user_save: 'blue',
    user_delete: 'red',
    user_reset_password: 'orange',
    config_import: 'purple',
    config_export: 'purple',
    group_save: 'blue',
    group_delete: 'red',
    group_publish: 'orange',
    group_rerun: 'cyan',
    notify_channel_save: 'blue',
    notify_channel_delete: 'red',
    notify_channel_reveal: 'orange',
    alert_rule_save: 'blue',
    alert_rule_delete: 'red',
    patrol_run: 'cyan',
    trigger_fire: 'arcoblue',
    api_token_create: 'cyan',
    api_token_revoke: 'gray',
  };

  // 按业务域分组，避免下拉一长串平铺
  const actionGroups = computed(() => [
    {
      label: t('auditList.groupTask'),
      actions: [
        'task_create',
        'task_rollback',
        'task_retry',
        'task_promote',
        'task_approve',
        'task_batch_approve',
        'task_reject',
        'task_cancel',
        'task_batch_cancel',
      ],
    },
    {
      label: t('auditList.groupService'),
      actions: [
        'service_save',
        'service_copy',
        'service_delete',
        'service_cron_run',
        'service_env_save',
      ],
    },
    {
      label: t('auditList.groupEnv'),
      actions: ['env_save', 'env_delete'],
    },
    {
      label: t('auditList.groupToolchain'),
      actions: [
        'toolchain_save',
        'toolchain_reprobe',
        'toolchain_reprobe_all',
        'toolchain_delete',
      ],
    },
    {
      label: t('auditList.groupAccessControl'),
      actions: [
        'credential_save',
        'credential_delete',
        'server_save',
        'server_delete',
        'server_test_ssh',
        'server_test_ssh_params',
        'role_save',
        'role_delete',
        'user_save',
        'user_delete',
        'user_reset_password',
      ],
    },
    {
      label: t('auditList.groupOrchestration'),
      actions: ['group_save', 'group_delete', 'group_publish', 'group_rerun'],
    },
    {
      label: t('auditList.groupNotify'),
      actions: [
        'notify_channel_save',
        'notify_channel_delete',
        'notify_channel_reveal',
        'alert_rule_save',
        'alert_rule_delete',
        'patrol_run',
      ],
    },
    {
      label: t('auditList.groupToken'),
      actions: ['api_token_create', 'api_token_revoke'],
    },
    {
      label: t('auditList.groupTrigger'),
      actions: ['trigger_fire'],
    },
    {
      label: t('auditList.groupSystem'),
      actions: ['config_import', 'config_export', 'disk_cleanup'],
    },
  ]);

  const actionLabel = (action: string) => {
    const key = `auditList.action_${action}`;
    const label = t(key);
    // 未登记的动作原样展示
    return label === key ? action : label;
  };

  const targetTypeLabel = (type: string) => {
    const key = `auditList.target_${type}`;
    const label = t(key);
    return label === key ? type : label;
  };

  /** 详情抽屉的请求文本：POST /api/jenkins/deploy/cancel */
  const requestLabel = (record: AuditItem) =>
    `${record.requestMethod || ''} ${record.requestUri || ''}`.trim();

  // 目标类型下拉选项，与 targetTypeLabel 文案对齐
  const targetTypeOptions = [
    'task',
    'service',
    'env',
    'toolchain',
    'credential',
    'server',
    'role',
    'user',
    'group',
    'config',
    'token',
    'notify_channel',
    'alert_rule',
    'patrol',
    'system',
  ];

  /** 操作人头像：首字母 + 稳定配色 */
  const operatorInitial = (name: string | null) =>
    (name || '?').charAt(0).toUpperCase();
  const operatorColor = (name: string | null) => hashColor(name || 'system');

  /** 相对时间：仅在 30 天内展示，更早的只保留绝对时间 */
  const relativeTime = (value: string) => {
    if (!value) {
      return '';
    }
    const ts = dayjs(value).valueOf();
    if (Number.isNaN(ts)) {
      return '';
    }
    const diff = Date.now() - ts;
    if (diff < 0) {
      return '';
    }
    if (diff < 60 * 1000) {
      return t('auditList.relativeJustNow');
    }
    if (diff < 60 * 60 * 1000) {
      return t('auditList.relativeMinutes', {
        n: Math.floor(diff / (60 * 1000)),
      });
    }
    if (diff < 24 * 60 * 60 * 1000) {
      return t('auditList.relativeHours', {
        n: Math.floor(diff / (60 * 60 * 1000)),
      });
    }
    if (diff < 30 * 24 * 60 * 60 * 1000) {
      return t('auditList.relativeDays', {
        n: Math.floor(diff / (24 * 60 * 60 * 1000)),
      });
    }
    return '';
  };

  const formattedDetail = computed(() => {
    const text = current.value?.detail;
    if (!text) {
      return '';
    }
    const trimmed = text.trim();
    // 详情可能是结构化 JSON，格式化后便于阅读
    if (!trimmed.startsWith('{') && !trimmed.startsWith('[')) {
      return text;
    }
    try {
      return JSON.stringify(JSON.parse(trimmed), null, 2);
    } catch {
      return text;
    }
  });

  const query = reactive({
    action: undefined as string | undefined,
    operator: '',
    targetType: undefined as string | undefined,
    beginTime: undefined as number | undefined,
    endTime: undefined as number | undefined,
    pageNum: 1,
    pageSize: 10,
  });
  const timeRange = ref<(string | number | Date)[]>([]);
  const exporting = ref(false);
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  // 筛选条件持久化
  useQueryPersist('audit', query);

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageAudits({ ...query });
      tableData.value = res.data?.list || [];
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const search = () => {
    query.pageNum = 1;
    loadData();
  };

  const onRangeChange = (
    value: (string | number | Date | undefined)[] | undefined
  ) => {
    query.beginTime = value?.[0] ? Number(value[0]) : undefined;
    query.endTime = value?.[1] ? Number(value[1]) : undefined;
    search();
  };

  /** 导出当前筛选条件下的审计日志为 CSV */
  const onExport = async () => {
    exporting.value = true;
    try {
      const res = await exportAudits({ ...query });
      const blob = new Blob([res.data], { type: 'text/csv;charset=utf-8' });
      const url = window.URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `audit_${dayjs().format('YYYYMMDDHHmmss')}.csv`;
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);
      window.URL.revokeObjectURL(url);
      Message.success(t('auditList.exportSuccess'));
    } catch {
      // 请求层已统一提示
    } finally {
      exporting.value = false;
    }
  };

  const resetQuery = () => {
    query.action = undefined;
    query.operator = '';
    query.targetType = undefined;
    query.beginTime = undefined;
    query.endTime = undefined;
    timeRange.value = [];
    search();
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

  const openDetail = (record: AuditItem) => {
    current.value = record;
    detailVisible.value = true;
  };

  const copyDetail = async () => {
    const text = formattedDetail.value;
    if (!text) {
      return;
    }
    try {
      await copyToClipboard(text);
      Message.success(t('auditList.copySuccess'));
    } catch {
      Message.error(t('auditList.copyFailed'));
    }
  };

  onMounted(() => {
    // 从持久化筛选条件恢复时间范围显示
    if (query.beginTime && query.endTime) {
      timeRange.value = [query.beginTime, query.endTime];
    }
    loadData();
  });
</script>

<style scoped lang="less">
  .audit-list {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }

  // 表格单元
  .action-cell {
    display: flex;
    gap: 4px;
    align-items: center;
    justify-content: center;
  }

  .target-cell {
    display: flex;
    gap: 6px;
    align-items: center;
    justify-content: center;
    min-width: 0;
  }

  .target-type {
    flex-shrink: 0;
    color: var(--color-text-3);
    font-size: 12px;
  }

  .target-name {
    overflow: hidden;
    color: var(--color-text-1);
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .target-id {
    flex-shrink: 0;
    color: var(--color-text-3);
    font-size: 12px;
    font-family: 'JetBrains Mono', Consolas, Menlo, monospace;
  }

  .operator-cell {
    display: inline-flex;
    gap: 8px;
    align-items: center;
  }

  .operator-name {
    color: var(--color-text-1);
    font-size: 13px;
  }

  .ip-cell {
    color: var(--color-text-2);
    font-size: 12px;
    font-family: 'JetBrains Mono', Consolas, Menlo, monospace;
  }

  .time-cell {
    display: flex;
    flex-direction: column;
    line-height: 18px;
  }

  .time-relative {
    color: var(--color-text-3);
    font-size: 12px;
  }

  // 抽屉内容（Drawer 会 teleport 到 body，样式不能嵌在 .audit-list 内）
  .detail-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 16px;
  }

  .detail-time {
    color: var(--color-text-3);
    font-size: 12px;
  }

  .detail-desc {
    margin-bottom: 20px;
  }

  .detail-section-title {
    margin-bottom: 8px;
    color: var(--color-text-1);
    font-weight: 500;
    font-size: 13px;
  }

  .detail-content {
    max-height: 320px;
    margin-bottom: 12px;
    padding: 12px;
    overflow: auto;
    background-color: var(--color-fill-1);
    border: 1px solid var(--color-border-2);
    border-radius: 8px;
  }

  .detail-pre {
    margin: 0;
    color: var(--color-text-2);
    font-size: 12px;
    font-family: 'JetBrains Mono', Consolas, Menlo, monospace;
    line-height: 20px;
    white-space: pre-wrap;
    word-break: break-all;
  }

  .detail-empty {
    color: var(--color-text-3);
    font-size: 12px;
  }

  .error-msg {
    margin-left: 8px;
    color: rgb(var(--red-6));
    font-size: 12px;
    word-break: break-all;
  }

  .duration-text {
    margin-left: 8px;
    color: var(--color-text-3);
    font-size: 12px;
  }
</style>
