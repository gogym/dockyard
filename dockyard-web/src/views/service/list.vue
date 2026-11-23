<template>
  <div class="service-list">
    <a-card class="general-card" :title="t('serviceList.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-input
          v-model="query.name"
          :placeholder="t('serviceList.namePlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-select
          v-model="query.serviceType"
          :placeholder="t('serviceList.typePlaceholder')"
          allow-clear
          style="width: 160px"
          @change="search"
        >
          <a-option value="backend">{{
            t('serviceList.typeBackend')
          }}</a-option>
          <a-option value="frontend">{{
            t('serviceList.typeFrontend')
          }}</a-option>
          <a-option value="infra">{{ t('serviceList.typeInfra') }}</a-option>
        </a-select>
        <a-select
          v-model="query.status"
          :placeholder="t('serviceList.statusPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option :value="1">{{ t('serviceList.statusEnabled') }}</a-option>
          <a-option :value="0">{{ t('serviceList.statusDisabled') }}</a-option>
        </a-select>
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('serviceList.search') }}
        </a-button>
        <a-button
          v-permission="['service:edit']"
          type="primary"
          status="success"
          data-tour="service-create"
          @click="openCreate"
        >
          <template #icon><icon-plus /></template>
          {{ t('serviceList.create') }}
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
        <a-radio-group
          data-tour="service-view-mode"
          :model-value="viewMode"
          type="button"
          size="small"
          @change="setViewMode"
        >
          <a-radio value="list">{{ t('serviceList.viewList') }}</a-radio>
          <a-radio value="card">{{ t('serviceList.viewCard') }}</a-radio>
        </a-radio-group>
        <a-button
          type="text"
          size="small"
          data-tour="service-tour-btn"
          @click="onTourReplay"
        >
          <template #icon><icon-play-circle /></template>
          {{ t('tour.replay') }}
        </a-button>
      </div>

      <!-- 表格 -->
      <a-table
        v-if="viewMode === 'list'"
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :size="tableSize"
        :row-selection="{ type: 'checkbox', showCheckedAll: true }"
        v-model:selected-keys="selectedKeys"
        :scroll="{ x: 1540 }"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            v-if="cols.isVisible('name')"
            :title="t('serviceList.colName')"
            data-index="name"
            :width="cols.getWidth('name')"
            align="center"
          />
          <a-table-column
            v-if="cols.isVisible('displayName')"
            :title="t('serviceList.colDisplayName')"
            data-index="displayName"
            :width="cols.getWidth('displayName')"
            align="center"
          />
          <a-table-column
            v-if="cols.isVisible('steps')"
            :title="t('serviceList.colSteps')"
            :width="cols.getWidth('steps')"
            align="center"
          >
            <template #cell="{ record }">
              <a-space size="mini" wrap>
                <a-tag
                  v-for="(step, i) in record.pipelineSteps || []"
                  :key="i"
                  size="small"
                  color="arcoblue"
                >
                  {{ step.name }}
                </a-tag>
                <a-tag
                  v-if="!(record.pipelineSteps && record.pipelineSteps.length)"
                  size="small"
                  color="gray"
                >
                  {{ t('serviceList.stepsAuto') }}
                </a-tag>
              </a-space>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('serviceType')"
            :title="t('serviceList.colServiceType')"
            :width="cols.getWidth('serviceType')"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag kind="service" :value="record.serviceType" />
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('tagEnvKey')"
            :title="t('serviceList.colTagEnvKey')"
            data-index="tagEnvKey"
            :width="cols.getWidth('tagEnvKey')"
            align="center"
          />
          <a-table-column
            v-if="cols.isVisible('defaultTag')"
            :title="t('serviceList.colDefaultTag')"
            data-index="defaultTag"
            :width="cols.getWidth('defaultTag')"
            align="center"
          />
          <a-table-column
            v-if="cols.isVisible('autoTrigger')"
            :title="t('serviceList.colAutoTrigger')"
            :width="cols.getWidth('autoTrigger')"
            align="center"
          >
            <template #cell="{ record }">
              <a-space
                v-if="record.webhookEnabled === 1 || record.cronEnabled === 1"
                size="mini"
              >
                <a-tag
                  v-if="record.webhookEnabled === 1"
                  size="small"
                  color="orangered"
                  >Webhook</a-tag
                >
                <a-tag
                  v-if="record.cronEnabled === 1"
                  size="small"
                  color="purple"
                  >Cron</a-tag
                >
              </a-space>
              <span v-else>-</span>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('healthCheck')"
            :title="t('serviceList.colHealthCheck')"
            :width="cols.getWidth('healthCheck')"
            ellipsis
            tooltip
            align="center"
          >
            <template #cell="{ record }">{{
              healthCheckUrlOf(record) || '-'
            }}</template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('status')"
            :title="t('serviceList.colStatus')"
            :width="cols.getWidth('status')"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('serviceList.statusEnabled')"
                :label-off="t('serviceList.statusDisabled')"
              />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('serviceList.colOperation')"
            :width="260"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <a-button size="mini" type="text" @click="openDetail(record)">{{
                t('serviceList.detail')
              }}</a-button>
              <a-button
                v-if="record.cronEnabled === 1 && has(['deploy:create'])"
                size="mini"
                type="text"
                status="warning"
                :loading="cronRunning.has(String(record.id))"
                @click="onCronRun(record)"
              >
                {{ t('serviceList.cronRunNow') }}
              </a-button>
              <a-button
                v-if="has(['service:edit'])"
                size="mini"
                type="text"
                @click="openEdit(record)"
              >
                {{ t('serviceList.edit') }}
              </a-button>
              <a-button
                v-if="has(['service:edit'])"
                size="mini"
                type="text"
                @click="onCopy(record)"
              >
                {{ t('serviceList.copy') }}
              </a-button>
              <a-button
                v-if="has(['service:delete'])"
                size="mini"
                type="text"
                status="danger"
                @click="onConfirmDelete(record)"
              >
                {{ t('serviceList.delete') }}
              </a-button>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('serviceList.emptyTitle')"
            :description="t('serviceList.emptyDesc')"
          >
            <a-button
              v-if="has(['service:edit'])"
              type="primary"
              size="small"
              @click="openCreate"
              >{{ t('serviceList.create') }}</a-button
            >
          </EmptyState>
        </template>
      </a-table>

      <!-- 批量启停 -->
      <div
        class="batch-bar"
        v-if="
          viewMode === 'list' &&
          selectedKeys.length > 0 &&
          has(['service:edit'])
        "
      >
        <a-space>
          <span>{{
            t('serviceList.selected', { count: selectedKeys.length })
          }}</span>
          <a-button
            size="small"
            type="outline"
            status="success"
            :loading="batchStatusLoading && batchStatusTarget === 1"
            :disabled="batchStatusLoading"
            @click="onBatchStatus(1)"
          >
            {{ t('serviceList.batchEnable') }}
          </a-button>
          <a-button
            size="small"
            type="outline"
            status="warning"
            :loading="batchStatusLoading && batchStatusTarget === 0"
            :disabled="batchStatusLoading"
            @click="onBatchStatus(0)"
          >
            {{ t('serviceList.batchDisable') }}
          </a-button>
        </a-space>
      </div>

      <!-- 卡片视图（近期成功率统计随视图挂载拉取，见 components/service-card-grid.vue） -->
      <ServiceCardGrid
        v-else-if="viewMode === 'card'"
        :items="tableData"
        :list-loading="loading"
        :total="pagination.total"
        :current="pagination.current"
        :page-size="pagination.pageSize"
        @detail="openDetail"
        @edit="openEdit"
        @remove="onConfirmDelete"
        @create="openCreate"
        @page-change="onPageChange"
      />
    </a-card>

    <!-- 服务详情抽屉（含版本时间线与服务×环境配置） -->
    <ServiceDetailDrawer ref="detailDrawerRef" :servers="serverOptions" />

    <!-- 新增/编辑抽屉（表单、步骤编排与模板体系见 components/service-form-drawer.vue） -->
    <ServiceFormDrawer
      ref="formDrawerRef"
      :servers="serverOptions"
      :credentials="credentialOptions"
      :toolchains="toolchainOptions"
      :notify-channels="notifyChannelOptions"
      @saved="loadData"
    />
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { useRoute } from 'vue-router';
  import useQueryPersist from '@/hooks/query-persist';
  import usePermission from '@/hooks/permission';
  import { Message } from '@arco-design/web-vue';
  import {
    pageServices,
    deleteService,
    copyService,
    batchServiceStatus,
    runCronNow,
    type ServiceItem,
  } from '@/api/service';
  import {
    listEnabledCredentials,
    type CredentialItem,
  } from '@/api/credential';
  import { pageServers, type ServerItem } from '@/api/server';
  import { listEnabledToolchains, type ToolchainItem } from '@/api/toolchain';
  import { listNotifyChannels, type NotifyChannelItem } from '@/api/notify';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import { confirmByInput } from '@/utils/confirm-input';
  import TableColumnSetting from '@/components/table-column-setting/index.vue';
  import { useTableColumns, type ColumnMeta } from '@/hooks/table-columns';
  import { useTableDensity } from '@/hooks/table-density';
  import { startTour, type TourStep, type TourBtnText } from '@/hooks/use-tour';
  import ServiceDetailDrawer from './components/service-detail-drawer.vue';
  import ServiceCardGrid from './components/service-card-grid.vue';
  import ServiceFormDrawer from './components/service-form-drawer.vue';
  import { healthCheckUrlOf } from './step-meta';

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const tableData = ref<ServiceItem[]>([]);
  const selectedKeys = ref<number[]>([]);

  // 新增/编辑抽屉与服务详情抽屉共用的下拉选项：进页加载一次（详情抽屉的环境配置同样依赖服务器列表）
  const credentialOptions = ref<CredentialItem[]>([]);
  const serverOptions = ref<ServerItem[]>([]);
  const toolchainOptions = ref<ToolchainItem[]>([]);
  const notifyChannelOptions = ref<NotifyChannelItem[]>([]);

  const query = reactive({
    name: '',
    serviceType: undefined as string | undefined,
    status: undefined as number | undefined,
    pageNum: 1,
    pageSize: 10,
  });
  // 深链支持：命令面板/关注服务跳转时带入搜索名或直达新建
  const route = useRoute();
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  // 筛选条件持久化
  useQueryPersist('service', query);

  // 列显隐与列宽配置；全局表格密度
  const columnMetas = computed<ColumnMeta[]>(() => [
    { key: 'name', title: t('serviceList.colName'), width: 180 },
    { key: 'displayName', title: t('serviceList.colDisplayName'), width: 140 },
    { key: 'steps', title: t('serviceList.colSteps'), width: 200 },
    { key: 'serviceType', title: t('serviceList.colServiceType'), width: 110 },
    { key: 'tagEnvKey', title: t('serviceList.colTagEnvKey'), width: 160 },
    { key: 'defaultTag', title: t('serviceList.colDefaultTag'), width: 100 },
    { key: 'autoTrigger', title: t('serviceList.colAutoTrigger'), width: 130 },
    { key: 'healthCheck', title: t('serviceList.colHealthCheck'), width: 200 },
    { key: 'status', title: t('serviceList.colStatus'), width: 90 },
  ]);
  const cols = useTableColumns('service.columns', columnMetas.value);
  const { size: tableSize } = useTableDensity();

  // ==================== 视图切换 ====================
  const VIEW_KEY = 'service.viewMode';
  const viewMode = ref<'list' | 'card'>(
    localStorage.getItem(VIEW_KEY) === 'card' ? 'card' : 'list'
  );

  const setViewMode = (mode: string | number | boolean) => {
    viewMode.value = mode === 'card' ? 'card' : 'list';
    localStorage.setItem(VIEW_KEY, viewMode.value);
  };

  // ==================== 定时构建 ====================

  /** 立即按定时构建配置执行一次（条件校验与定时触发一致，结果见部署列表） */
  const cronRunning = ref<Set<string>>(new Set());

  const onCronRun = async (record: ServiceItem) => {
    const key = String(record.id);
    // 每次成功调用都会排入一个新的构建/部署任务，连点等于并发重复部署
    if (cronRunning.value.has(key)) {
      return;
    }
    cronRunning.value.add(key);
    try {
      await runCronNow(record.id);
      Message.success(t('serviceList.cronRunNowSuccess'));
    } catch {
      // 请求层已统一提示
    } finally {
      cronRunning.value.delete(key);
    }
  };

  // ==================== 凭据/服务器选项加载 ====================

  const loadOptions = async () => {
    try {
      const [credRes, srvRes, tcRes, chRes] = await Promise.all([
        listEnabledCredentials(),
        pageServers({ pageNum: 1, pageSize: 100 }),
        listEnabledToolchains(),
        listNotifyChannels(),
      ]);
      credentialOptions.value = credRes.data || [];
      serverOptions.value = (srvRes.data?.list || []).filter(
        (item) => item.status === 1
      );
      toolchainOptions.value = tcRes.data || [];
      notifyChannelOptions.value = chRes.data || [];
    } catch {
      // 请求层已统一提示
    }
  };

  // ==================== 列表与保存 ====================

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageServices({ ...query });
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

  const formDrawerRef = ref<InstanceType<typeof ServiceFormDrawer>>();

  const openCreate = () => formDrawerRef.value?.openCreate();

  /** 编辑：表单填充、旧数据迁移与草稿绑定都在抽屉内部完成 */
  const openEdit = (record: ServiceItem) =>
    formDrawerRef.value?.openEdit(record);

  // ==================== 服务详情 ====================

  const detailDrawerRef = ref<InstanceType<typeof ServiceDetailDrawer>>();

  const openDetail = (record: ServiceItem) => {
    detailDrawerRef.value?.open(record);
  };

  const onCopy = async (record: ServiceItem) => {
    try {
      await copyService(record.id);
      Message.success(t('serviceList.copySuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  const onDelete = async (record: ServiceItem) => {
    try {
      await deleteService(record.id);
      Message.success(t('serviceList.deleteSuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  /** 删除前输入服务名称二次确认（服务删除影响其部署任务与回滚能力） */
  const onConfirmDelete = async (record: ServiceItem) => {
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content: t('serviceList.deleteConfirm'),
      keyword: record.name,
    });
    if (ok) {
      await onDelete(record);
    }
  };

  const batchStatusLoading = ref(false);
  const batchStatusTarget = ref(1);

  const onBatchStatus = async (status: number) => {
    if (batchStatusLoading.value) {
      return;
    }
    batchStatusTarget.value = status;
    batchStatusLoading.value = true;
    try {
      await batchServiceStatus([...selectedKeys.value], status);
      Message.success(t('serviceList.batchSuccess'));
      selectedKeys.value = [];
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      batchStatusLoading.value = false;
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
        title: t('serviceList.tourWelcomeTitle'),
        description: t('serviceList.tourWelcomeDesc'),
      },
    },
    {
      element: '[data-tour="service-create"]',
      popover: {
        title: t('serviceList.tourCreateTitle'),
        description: t('serviceList.tourCreateDesc'),
      },
    },
    {
      element: '[data-tour="service-view-mode"]',
      popover: {
        title: t('serviceList.tourViewTitle'),
        description: t('serviceList.tourViewDesc'),
      },
    },
    {
      popover: {
        title: t('serviceList.tourDetailTitle'),
        description: t('serviceList.tourDetailDesc'),
      },
    },
  ];

  const startServiceTour = (force = false) => {
    startTour('service', buildTourSteps(), tourBtnText(), force);
  };

  const onTourReplay = () => startServiceTour(true);

  onMounted(() => {
    // 深链：?name=xxx 预填搜索，?action=create 直达新建
    const queryName = String(route.query.name || '').trim();
    if (queryName) {
      query.name = queryName;
    }
    loadData();
    loadOptions();
    if (route.query.action === 'create') {
      window.setTimeout(() => openCreate(), 300);
    }
    // 首次进入延迟启动引导，等待表格渲染完成
    window.setTimeout(() => startServiceTour(), 800);
  });
</script>

<style scoped lang="less">
  .service-list {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    .batch-bar {
      margin-top: 12px;
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }

  // 新增/编辑抽屉（表单、步骤编排、变量组、cron、通知）样式已随 components/service-form-drawer.vue 迁移
  // 卡片视图样式已随 components/service-card-grid.vue 迁移
</style>
