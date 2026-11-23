<template>
  <!-- 服务详情抽屉 -->
  <a-drawer
    v-model:visible="detailVisible"
    :title="t('serviceList.detailTitle')"
    :width="820"
    unmount-on-close
  >
    <a-spin :loading="detailLoading" style="width: 100%">
      <template v-if="detailService">
        <a-descriptions :column="2" size="small" bordered class="detail-desc">
          <a-descriptions-item :label="t('serviceList.colName')">
            {{ detailService.name }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.colDisplayName')">
            {{ detailService.displayName || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.colServiceType')">
            <StatusTag kind="service" :value="detailService.serviceType" />
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.colDeployType')">
            {{ detailService.deployType }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.deployDir')">
            {{ detailService.deployDir || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.colDefaultTag')">
            {{ detailService.defaultTag || '-' }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.defaultServer')">
            {{ detailServerName }}
          </a-descriptions-item>
          <a-descriptions-item :label="t('serviceList.healthCheckUrl')">
            {{ healthCheckUrlOf(detailService) || '-' }}
          </a-descriptions-item>
        </a-descriptions>

        <div class="detail-stats">
          <div class="detail-stat">
            <span class="detail-stat-label">{{
              t('serviceList.recentSuccessRate')
            }}</span>
            <span class="detail-stat-value">{{ detailSuccessRate }}%</span>
          </div>
          <div class="detail-stat">
            <span class="detail-stat-label">{{
              t('serviceList.recentAvgCost')
            }}</span>
            <span class="detail-stat-value">{{
              formatCost(detailAvgCost)
            }}</span>
          </div>
          <div class="detail-stat">
            <span class="detail-stat-label">{{
              t('serviceList.lastDeploy')
            }}</span>
            <span class="detail-stat-value">{{
              detailTasks[0]?.createdAt || '-'
            }}</span>
          </div>
        </div>

        <div class="detail-section-title detail-section-with-action">
          {{ t('serviceList.recentTasks') }}
          <a-space size="mini">
            <a-button
              v-if="has(['service:edit'])"
              size="mini"
              type="text"
              @click="openServiceEnvConfig"
            >
              <template #icon><icon-cloud /></template>
              {{ t('serviceList.envConfigOpen') }}
            </a-button>
            <a-button size="mini" type="text" @click="openVersionTimeline">
              <template #icon><icon-history /></template>
              {{ t('serviceList.vtOpen') }}
            </a-button>
          </a-space>
        </div>
        <a-table
          :data="detailTasks"
          :pagination="detailPagination"
          size="small"
          :scroll="{ x: 640 }"
          @page-change="onDetailPageChange"
        >
          <template #columns>
            <a-table-column
              :title="t('deployList.colTag')"
              data-index="deployTag"
              :width="130"
            />
            <a-table-column
              :title="t('dashboard.workplace.colStatus')"
              :width="100"
              align="center"
            >
              <template #cell="{ record }">
                <StatusTag kind="task" :value="record.status" />
              </template>
            </a-table-column>
            <a-table-column
              :title="t('dashboard.workplace.colTriggerBy')"
              data-index="triggerBy"
              :width="110"
            />
            <a-table-column
              :title="t('deployList.colCost')"
              :width="90"
              align="center"
            >
              <template #cell="{ record }">{{
                formatCost(record.costMs)
              }}</template>
            </a-table-column>
            <a-table-column
              :title="t('dashboard.workplace.colCreatedAt')"
              data-index="createdAt"
              :width="170"
            />
          </template>
        </a-table>
      </template>
    </a-spin>
  </a-drawer>

  <!-- 版本时间线（对比/回滚/晋级） -->
  <VersionTimeline
    v-model:visible="timelineVisible"
    :server-id="detailService?.defaultServerId ?? undefined"
    :service-id="detailService?.id"
    :service-name="detailService?.displayName || detailService?.name"
    :server-env-id="detailServerEnvId"
    @rolled-back="onTimelineRolledBack"
    @promoted="onTimelineRolledBack"
  />

  <!-- 服务×环境配置弹窗 -->
  <a-modal
    v-model:visible="svcEnvVisible"
    :title="t('serviceList.envConfigTitle')"
    :width="680"
    :mask-closable="false"
    unmount-on-close
    @before-ok="onSvcEnvSubmit"
  >
    <a-alert type="info" class="svc-env-alert">{{
      t('serviceList.envConfigHint')
    }}</a-alert>
    <a-table
      :data="svcEnvRows"
      :pagination="false"
      size="small"
      :bordered="{ cell: true }"
    >
      <template #columns>
        <a-table-column :title="t('serviceList.envConfigEnv')" :width="150">
          <template #cell="{ record }"
            >{{ record.envName }}（{{ record.envCode }}）</template
          >
        </a-table-column>
        <a-table-column :title="t('serviceList.envConfigServer')" :width="200">
          <template #cell="{ record }">
            <a-select v-model="record.serverId" allow-clear size="small">
              <a-option
                v-if="staleEnvServer(record)"
                :value="record.serverId"
                disabled
              >
                {{ envServerStaleText(record) }}
              </a-option>
              <a-option v-for="s in targetOptions" :key="s.id" :value="s.id">{{
                s.name
              }}</a-option>
            </a-select>
          </template>
        </a-table-column>
        <a-table-column :title="t('serviceList.envConfigTag')">
          <template #cell="{ record }">
            <a-input
              v-model="record.tag"
              size="small"
              :max-length="64"
              allow-clear
            />
          </template>
        </a-table-column>
        <a-table-column :title="t('serviceList.envConfigProfile')">
          <template #cell="{ record }">
            <a-input
              v-model="record.profile"
              size="small"
              :max-length="32"
              allow-clear
            />
          </template>
        </a-table-column>
      </template>
    </a-table>
  </a-modal>
</template>

<script setup lang="ts">
  import { computed, reactive, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import usePermission from '@/hooks/permission';
  import { pageTasks, type TaskItem } from '@/api/deploy';
  import { isTargetServer, type ServerItem } from '@/api/server';
  import type { ServiceItem } from '@/api/service';
  import {
    listEnvs,
    listServiceEnvConfig,
    saveServiceEnvConfig,
  } from '@/api/env';
  import type { Id } from '@/api/id';
  import StatusTag from '@/components/status-tag/index.vue';
  import VersionTimeline from '@/components/version-timeline/index.vue';
  import { healthCheckUrlOf } from '../step-meta';
  import { formatCost } from '../composables/use-service-stats';

  const { t } = useI18n();
  const { has } = usePermission();

  const props = defineProps<{
    /** 全部启用中的服务器（默认服务器名称展示与环境配置下拉） */
    servers: ServerItem[];
  }>();

  // ==================== 详情数据 ====================

  const detailVisible = ref(false);
  const detailLoading = ref(false);
  const detailService = ref<ServiceItem | null>(null);
  const detailTasks = ref<TaskItem[]>([]);
  /** 统计用近期快照（近 20 次）：成功率/平均耗时口径不随表格翻页变化 */
  const detailStatTasks = ref<TaskItem[]>([]);
  const detailPagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  /** 默认服务器名称（未配置时提示） */
  const detailServerName = computed(() => {
    const serverId = detailService.value?.defaultServerId;
    if (!serverId) {
      return t('serviceList.detailNoServer');
    }
    const server = props.servers.find((item) => item.id === serverId);
    return server ? `${server.name}（${server.host}）` : `#${serverId}`;
  });

  /** 近期成功率：仅统计已结束（成功/失败）任务（基于近 20 次快照） */
  const detailSuccessRate = computed(() => {
    const finished = detailStatTasks.value.filter(
      (task) => task.status === 'success' || task.status === 'failed'
    );
    if (!finished.length) {
      return 0;
    }
    const success = finished.filter((task) => task.status === 'success').length;
    return Math.round((success / finished.length) * 1000) / 10;
  });

  const detailAvgCost = computed(() => {
    const costs = detailStatTasks.value
      .filter((task) => task.status === 'success')
      .map((task) => task.costMs)
      .filter((cost) => cost > 0);
    if (!costs.length) {
      return 0;
    }
    return Math.round(
      costs.reduce((sum, cost) => sum + cost, 0) / costs.length
    );
  });

  const openDetail = async (record: ServiceItem) => {
    detailService.value = record;
    detailTasks.value = [];
    detailStatTasks.value = [];
    detailPagination.total = 0;
    detailPagination.current = 1;
    detailVisible.value = true;
    detailLoading.value = true;
    try {
      // 表格分页展示（每页 10 条）；统计另拉一次近 20 次快照，口径不随翻页变化
      const [statRes, pageRes] = await Promise.all([
        pageTasks({ serviceId: record.id, pageNum: 1, pageSize: 20 }),
        pageTasks({
          serviceId: record.id,
          pageNum: 1,
          pageSize: detailPagination.pageSize,
        }),
      ]);
      detailStatTasks.value = statRes.data?.list || [];
      detailTasks.value = pageRes.data?.list || [];
      detailPagination.total = pageRes.data?.total || 0;
      detailPagination.current = pageRes.data?.pageNum || 1;
    } catch {
      detailTasks.value = [];
      detailStatTasks.value = [];
    } finally {
      detailLoading.value = false;
    }
  };

  /** 详情抽屉内翻页：按服务拉取对应页 */
  const onDetailPageChange = async (page: number) => {
    const service = detailService.value;
    if (!service) {
      return;
    }
    detailLoading.value = true;
    try {
      const res = await pageTasks({
        serviceId: service.id,
        pageNum: page,
        pageSize: detailPagination.pageSize,
      });
      detailTasks.value = res.data?.list || [];
      detailPagination.total = res.data?.total || 0;
      detailPagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      detailLoading.value = false;
    }
  };

  // ==================== 版本时间线 ====================

  const timelineVisible = ref(false);

  /** 当前详情服务的默认服务器归属环境（时间线晋级入口显隐用） */
  const detailServerEnvId = computed(() => {
    const sid = detailService.value?.defaultServerId;
    if (!sid) {
      return null;
    }
    return props.servers.find((s) => s.id === sid)?.envId ?? null;
  });

  /** 打开版本时间线（需已配置默认部署服务器） */
  const openVersionTimeline = () => {
    const service = detailService.value;
    if (!service) {
      return;
    }
    if (!service.defaultServerId) {
      Message.warning(t('serviceList.vtNoServer'));
      return;
    }
    timelineVisible.value = true;
  };

  /** 时间线内发起回滚成功后刷新近期任务列表 */
  const onTimelineRolledBack = () => {
    if (detailService.value) {
      openDetail(detailService.value);
    }
  };

  // ==================== 服务×环境配置 ====================

  interface SvcEnvRow {
    envId: Id;
    envName: string;
    envCode: string;
    serverId: Id | undefined;
    tag: string;
    profile: string;
  }
  const svcEnvVisible = ref(false);
  const svcEnvRows = ref<SvcEnvRow[]>([]);

  /** 环境配置的部署服务器候选：只列用途包含「部署」的机器（仅构建的机器收不到晋级/部署） */
  const targetOptions = computed(() => props.servers.filter(isTargetServer));

  /** 行上残留的服务器已不可选（被删除/禁用，或用途改成了仅构建） */
  const staleEnvServer = (row: SvcEnvRow) =>
    row.serverId != null &&
    !targetOptions.value.some((s) => String(s.id) === String(row.serverId));

  /** 残留值提示：机器还在列表但用途不符时说清是用途问题而不是“已删除” */
  const envServerStaleText = (row: SvcEnvRow) => {
    const machine = props.servers.find(
      (s) => String(s.id) === String(row.serverId)
    );
    return machine
      ? t('serviceList.nonTargetServerOption', { name: machine.name })
      : t('serviceList.staleServerOption', { id: row.serverId });
  };

  /** 打开环境配置：全环境行 + 已有配置回填 */
  const openServiceEnvConfig = async () => {
    const service = detailService.value;
    if (!service) {
      return;
    }
    try {
      const [envRes, cfgRes] = await Promise.all([
        listEnvs(),
        listServiceEnvConfig(service.id),
      ]);
      const cfgMap = new Map(
        (cfgRes.data || []).map((item) => [String(item.envId), item])
      );
      svcEnvRows.value = (envRes.data || [])
        .slice()
        .sort((a, b) => a.sortOrder - b.sortOrder)
        .map((env) => {
          const cfg = cfgMap.get(String(env.id));
          return {
            envId: env.id,
            envName: env.name,
            envCode: env.code,
            serverId: cfg?.serverId || undefined,
            tag: cfg?.tag || '',
            profile: cfg?.profile || '',
          };
        });
      svcEnvVisible.value = true;
    } catch {
      // 请求层已统一提示
    }
  };

  /** 保存环境配置（仅提交已指定服务器的环境行，全量覆盖） */
  const onSvcEnvSubmit = async () => {
    const service = detailService.value;
    if (!service) {
      return false;
    }
    // 行上残留不可用的部署目标时先引导重选：放过去等于写下一条只能在晋级时才报错的配置
    const staleRow = svcEnvRows.value.find(staleEnvServer);
    if (staleRow) {
      Message.warning(
        t('serviceList.envConfigStaleServer', { env: staleRow.envName })
      );
      return false;
    }
    try {
      await saveServiceEnvConfig({
        serviceId: service.id,
        items: svcEnvRows.value
          .filter((row) => row.serverId)
          .map((row) => ({
            envId: row.envId,
            serverId: row.serverId!,
            tag: row.tag.trim() || null,
            profile: row.profile.trim() || null,
          })),
      });
      Message.success(t('serviceList.envConfigSaved'));
      return true;
    } catch {
      return false;
    }
  };

  defineExpose({ open: openDetail });
</script>

<style scoped lang="less">
  // 服务×环境配置弹窗提示
  .svc-env-alert {
    margin-bottom: 12px;
  }

  .detail-desc {
    :deep(.arco-descriptions-item-label) {
      width: 120px;
      color: var(--color-text-3);
    }
  }

  .detail-stats {
    display: flex;
    gap: 16px;
    margin: 16px 0;

    .detail-stat {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: 4px;
      padding: 12px;
      background-color: var(--color-fill-1);
      border-radius: 4px;
    }

    .detail-stat-label {
      color: var(--color-text-3);
      font-size: 12px;
    }

    .detail-stat-value {
      font-weight: 600;
      font-size: 20px;
      font-variant-numeric: tabular-nums;
    }
  }

  .detail-section-title {
    margin: 16px 0 8px;
    font-weight: 500;
    font-size: 14px;
  }

  // 带操作按钮的区块标题（如近期任务旁的版本时间线入口）
  .detail-section-with-action {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }
</style>
