<template>
  <div class="deploy-status">
    <a-card class="general-card" :title="t('statusPage.title')">
      <!-- 筛选栏：服务器必选（容器状态按服务器维度查询），服务名过滤 -->
      <div class="filter-bar">
        <a-select
          v-model="queryServerId"
          :placeholder="t('statusPage.serverPlaceholder')"
          style="width: 220px"
          @change="loadAll"
        >
          <a-option v-for="s in servers" :key="s.id" :value="s.id">
            {{ s.name }}（{{ s.host }}）
          </a-option>
        </a-select>
        <a-input
          v-model="keyword"
          :placeholder="t('statusPage.servicePlaceholder')"
          allow-clear
          style="width: 200px"
        />
        <a-button type="primary" :loading="loading" @click="loadAll">
          <template #icon><icon-search /></template>
          {{ t('statusPage.refresh') }}
        </a-button>
        <a-radio-group v-model="viewMode" type="button" size="small">
          <a-radio value="list">{{ t('statusPage.viewList') }}</a-radio>
          <a-radio value="card">{{ t('statusPage.viewCard') }}</a-radio>
        </a-radio-group>
      </div>

      <!-- 列表视图：一行一个容器 -->
      <template v-if="viewMode === 'list'">
        <a-table
          :data="rows"
          :loading="loading"
          :pagination="false"
          size="small"
          :bordered="{ cell: true }"
          :scroll="{ x: 1180 }"
        >
          <template #columns>
            <a-table-column
              :title="t('statusPage.colServer')"
              :width="130"
              ellipsis
              tooltip
            >
              <template #cell="{ record }">{{ serverName }}</template>
            </a-table-column>
            <a-table-column
              :title="t('statusPage.colService')"
              :width="180"
              ellipsis
              tooltip
            >
              <template #cell="{ record }">
                {{ record.displayName || record.serviceName }}
                <span class="compose-name">{{ record.serviceName }}</span>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('statusPage.colContainer')"
              :width="220"
              ellipsis
              tooltip
            >
              <template #cell="{ record }">{{ record.name || '-' }}</template>
            </a-table-column>
            <a-table-column :title="t('statusPage.colStatus')" :width="110">
              <template #cell="{ record }">
                <!-- 查询失败的服务：状态列直接展示失败原因（tooltip），不散落在表格外 -->
                <a-tooltip
                  v-if="record.error"
                  :content="record.error"
                  position="tl"
                >
                  <a-tag color="red">{{ t('statusPage.queryFailed') }}</a-tag>
                </a-tooltip>
                <StatusTag
                  v-else
                  kind="container"
                  :value="record.state"
                  :title="record.status || record.state"
                />
              </template>
            </a-table-column>
            <a-table-column :title="t('statusPage.colHealth')" :width="110">
              <template #cell="{ record }">
                <StatusTag
                  v-if="record.health"
                  kind="health"
                  :value="record.health"
                />
                <span v-else>-</span>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('statusPage.colPorts')"
              data-index="ports"
              :width="220"
              ellipsis
              tooltip
            />
            <a-table-column
              :title="t('statusPage.colImage')"
              data-index="image"
              ellipsis
              tooltip
            />
            <a-table-column
              :title="t('statusPage.colOperation')"
              :width="90"
              :fixed="'right'"
              align="center"
            >
              <template #cell="{ record }">
                <a-button
                  size="mini"
                  type="text"
                  :disabled="!!record.error"
                  @click="openLogs(record.serviceId, record.serviceName)"
                >
                  {{ t('statusPage.logs') }}
                </a-button>
              </template>
            </a-table-column>
          </template>
          <template #empty>
            <EmptyState
              :title="t('statusPage.emptyTitle')"
              :description="t('statusPage.emptyDesc')"
            />
          </template>
        </a-table>
      </template>

      <!-- 卡片视图：一张卡片一个服务 -->
      <div v-else class="status-cards">
        <a-spin :loading="loading" style="width: 100%">
          <div v-if="cards.length || failedServices.length" class="card-grid">
            <div v-for="card in cards" :key="card.id" class="status-card">
              <div class="card-head">
                <div class="card-title">
                  <span class="card-name">{{
                    card.displayName || card.serviceName
                  }}</span>
                  <a-tag v-if="card.running > 0" size="small" color="green">
                    {{ t('statusPage.runningCount', { n: card.running }) }}
                  </a-tag>
                  <a-tag v-else size="small" color="red">{{
                    t('statusPage.noneRunning')
                  }}</a-tag>
                </div>
                <a-button
                  size="mini"
                  type="text"
                  @click="openLogs(card.id, card.serviceName)"
                >
                  {{ t('statusPage.logs') }}
                </a-button>
              </div>
              <div class="card-subname">
                {{ card.serviceName }} · {{ serverName }}
              </div>
              <div v-if="card.containers.length" class="card-containers">
                <div
                  v-for="(c, i) in card.containers"
                  :key="i"
                  class="container-row"
                >
                  <StatusTag
                    kind="container"
                    :value="c.state"
                    :title="c.status || c.state"
                  />
                  <span class="container-name" :title="c.name">{{
                    c.name
                  }}</span>
                  <StatusTag v-if="c.health" kind="health" :value="c.health" />
                  <span
                    v-if="c.ports"
                    class="container-ports"
                    :title="c.ports"
                    >{{ c.ports }}</span
                  >
                </div>
              </div>
              <div v-else class="card-empty">{{
                t('statusPage.noContainer')
              }}</div>
            </div>
            <div
              v-for="fail in failedServices"
              :key="fail.id"
              class="status-card failed"
            >
              <div class="card-head">
                <div class="card-title">
                  <span class="card-name">{{
                    fail.displayName || fail.name
                  }}</span>
                  <a-tag size="small" color="red">{{
                    t('statusPage.queryFailed')
                  }}</a-tag>
                </div>
              </div>
              <div class="card-empty fail-reason">{{ fail.error }}</div>
            </div>
          </div>
          <EmptyState
            v-else
            :title="t('statusPage.emptyTitle')"
            :description="t('statusPage.emptyDesc')"
          />
        </a-spin>
      </div>
    </a-card>

    <!-- 容器运行日志抽屉：拉取 + 实时追踪 -->
    <ContainerLogDrawer
      v-model:visible="logVisible"
      :server-id="queryServerId ?? null"
      :service-id="logServiceId"
      :service-name="logServiceName"
    />
  </div>
</template>

<script setup lang="ts">
  import { ref, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { useRoute } from 'vue-router';
  import {
    fetchDeployedServices,
    fetchServiceStatus,
    type ContainerStatus,
    type ServiceStatusResult,
  } from '@/api/deploy';
  import { pageServers, type ServerItem } from '@/api/server';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import type { Id } from '@/api/id';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import ContainerLogDrawer from './components/container-log-drawer.vue';

  const { t } = useI18n();
  const route = useRoute();

  // ---------- 筛选与选项 ----------
  const servers = ref<ServerItem[]>([]);
  const queryServerId = ref<Id | undefined>(undefined);
  const keyword = ref('');
  const viewMode = ref<'list' | 'card'>('list');
  const loading = ref(false);

  const serverName = computed(
    () => servers.value.find((s) => s.id === queryServerId.value)?.name || '-'
  );

  // ---------- 状态查询 ----------
  interface ServiceStatusState {
    result: ServiceStatusResult | null;
    error: string;
  }
  const composeServices = ref<ServiceItem[]>([]);
  /** 服务 ID → 状态；键统一为字符串，雪花 ID 运行时是 string */
  const statusMap = ref<Record<string, ServiceStatusState>>({});
  /** 当前服务器上成功部署过的服务 ID（字符串形式防雪花精度丢失）；空表示尚未拉取 */
  const deployedIds = ref<string[]>([]);
  const stateOf = (serviceId: Id) => statusMap.value[String(serviceId)];

  /**
   * 命中过滤条件的服务：仅显示成功部署过的服务，
   * 未部署过的服务（无 compose 产物）查询也只是空结果，无展示意义
   */
  const filteredServices = computed(() => {
    const idSet = new Set(deployedIds.value);
    const base = composeServices.value.filter((s) => idSet.has(String(s.id)));
    const kw = keyword.value.trim().toLowerCase();
    if (!kw) {
      return base;
    }
    return base.filter(
      (s) =>
        s.name.toLowerCase().includes(kw) ||
        (s.displayName || '').toLowerCase().includes(kw)
    );
  });

  interface ContainerRow {
    serviceId: Id;
    serviceName: string;
    displayName: string;
    name?: string;
    state?: string;
    status?: string;
    health?: string;
    image?: string;
    ports?: string;
    /** 查询失败原因（有值时状态列显示失败，无容器数据） */
    error?: string;
  }

  /**
   * 列表视图行：服务×容器展开；查询失败的服务也生成一行（error 字段），
   * 失败原因在状态列 tooltip 展示，与运行状态同一处呈现
   */
  const rows = computed<ContainerRow[]>(() =>
    filteredServices.value.flatMap((s) => {
      const state = stateOf(s.id);
      if (state && !state.result) {
        return [
          {
            serviceId: s.id,
            serviceName: s.name,
            displayName: s.displayName || s.name,
            error: state.error,
          },
        ];
      }
      return (state?.result?.containers || []).map((c) => ({
        serviceId: s.id,
        serviceName: s.name,
        displayName: s.displayName || s.name,
        ...c,
      }));
    })
  );

  interface StatusCard {
    id: Id;
    serviceName: string;
    displayName: string;
    containers: ContainerStatus[];
    running: number;
  }

  /**
   * 卡片视图数据：按服务聚合。
   * 查询失败的服务不在此渲染（由 failedServices 渲染失败卡），
   * 否则同一服务会同时出现“无运行容器”和“查询失败”两张卡
   */
  const cards = computed<StatusCard[]>(() =>
    filteredServices.value
      .filter((s) => {
        const state = stateOf(s.id);
        return !state || state.result;
      })
      .map((s) => {
        const containers = stateOf(s.id)?.result?.containers || [];
        return {
          id: s.id,
          serviceName: s.name,
          displayName: s.displayName || s.name,
          containers,
          running: containers.filter((c) => c.state === 'running').length,
        };
      })
  );

  /** 查询失败的服务（SSH 断连/部署目录缺失等） */
  const failedServices = computed(() =>
    filteredServices.value
      .filter((s) => {
        const state = stateOf(s.id);
        return state && !state.result;
      })
      .map((s) => ({
        id: s.id,
        name: s.name,
        displayName: s.displayName,
        error: stateOf(s.id).error,
      }))
  );

  /**
   * 提取可读错误信息：HTTP 错误时 axios 的 e.message 是通用文案，
   * 后端返回的真实原因在 e.response.data.msg
   */
  const errorMessage = (e: unknown): string => {
    const data = (e as { response?: { data?: { msg?: string } } })?.response
      ?.data;
    if (data?.msg) {
      return data.msg;
    }
    return e instanceof Error ? e.message : String(e);
  };

  /**
   * 进行中的查询序号：切换服务器或点刷新会自增，旧批次回来后直接丢弃。
   * 不加这道锁时，慢服务器上还在逐服务取状态的请求会继续写入 statusMap，
   * 且 fetchServiceStatus 读的是切换后的 queryServerId，等于用旧服务的 ID 查新服务器。
   */
  let loadSeq = 0;

  /**
   * 并发限流逐服务查状态（每批 5 个），单服务失败不阻塞其余服务
   */
  const loadAll = async () => {
    if (!queryServerId.value) {
      return;
    }
    const seq = loadSeq + 1;
    loadSeq = seq;
    // 本次查询的目标服务器一次取定，中途切换下拉框也不会把请求打到新服务器上
    const serverId = queryServerId.value;
    loading.value = true;
    statusMap.value = {};
    // 清掉上一台服务器的部署名单，避免切换瞬间仍渲染旧服务的行
    deployedIds.value = [];
    try {
      // 先拉取“成功部署过的服务”名单，过滤后再逐个查容器状态
      const deployedRes = await fetchDeployedServices(serverId);
      if (seq !== loadSeq) {
        return;
      }
      deployedIds.value = deployedRes.data || [];
    } catch {
      // 名单拉取失败时不展示任何服务，避免误显示未部署服务
      if (seq === loadSeq) {
        loading.value = false;
      }
      return;
    }
    const services = filteredServices.value;
    // 取状态函数定义在循环外：循环内建闭包会让 lint 判定它捕获可变的 loadSeq，
    // 而且每批都重建同一个函数没有意义
    const loadOne = async (s: ServiceItem) => {
      try {
        const res = await fetchServiceStatus(serverId, s.id);
        if (seq !== loadSeq) {
          return;
        }
        statusMap.value[String(s.id)] = {
          result: res.data || { output: '', containers: [] },
          error: '',
        };
      } catch (e) {
        if (seq !== loadSeq) {
          return;
        }
        statusMap.value[String(s.id)] = {
          result: null,
          error: errorMessage(e),
        };
      }
    };
    const BATCH = 5;
    try {
      for (let i = 0; i < services.length; i += BATCH) {
        await Promise.all(services.slice(i, i + BATCH).map(loadOne));
        if (seq !== loadSeq) {
          return;
        }
      }
    } finally {
      if (seq === loadSeq) {
        loading.value = false;
      }
    }
  };

  // ---------- 日志抽屉 ----------
  const logVisible = ref(false);
  const logServiceId = ref<Id | null>(null);
  const logServiceName = ref('');

  const openLogs = (serviceId: Id, serviceName: string) => {
    logServiceId.value = serviceId;
    logServiceName.value = serviceName;
    logVisible.value = true;
  };

  // ---------- 初始化 ----------
  onMounted(async () => {
    try {
      const [serverRes, serviceRes] = await Promise.all([
        pageServers({ pageNum: 1, pageSize: 100, status: 1 }),
        listEnabledServices(),
      ]);
      servers.value = serverRes.data?.list || [];
      // 仅 docker_compose 类型服务有容器状态；脚本类型服务无 compose 语义
      composeServices.value = (serviceRes.data || []).filter(
        (s) => s.deployType === 'docker_compose'
      );
      // 深链支持 ?serverId=<id>（部署页跳转入口）；ID 为字符串，需归一后比对，勿 Number() 丢精度
      const deepLinkId = route.query.serverId
        ? String(route.query.serverId)
        : '';
      const matched = deepLinkId
        ? servers.value.find((s) => String(s.id) === deepLinkId)
        : undefined;
      queryServerId.value = matched?.id ?? servers.value[0]?.id;
      if (queryServerId.value) {
        loadAll();
      }
    } catch {
      // 请求层已统一提示
    }
  });
</script>

<style scoped lang="less">
  .deploy-status {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    .compose-name {
      margin-left: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .status-cards {
    .card-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
      gap: 16px;
    }

    .status-card {
      padding: 16px;
      background-color: var(--color-bg-2);
      border: 1px solid var(--color-border-2);
      border-radius: 8px;

      &.failed {
        border-color: rgb(var(--red-6) 0.4);
      }
    }

    .card-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
    }

    .card-title {
      display: flex;
      gap: 8px;
      align-items: center;
      min-width: 0;
    }

    .card-name {
      overflow: hidden;
      font-weight: 500;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .card-subname {
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }

    .card-containers {
      margin-top: 12px;
    }

    .container-row {
      display: flex;
      gap: 8px;
      align-items: center;
      padding: 6px 0;
      font-size: 13px;
      border-bottom: 1px solid var(--color-border-1);

      &:last-child {
        border-bottom: none;
      }
    }

    .container-name {
      flex-shrink: 0;
      max-width: 45%;
      overflow: hidden;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .container-ports {
      flex: 1;
      overflow: hidden;
      color: var(--color-text-3);
      font-size: 12px;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .card-empty {
      margin-top: 12px;
      color: var(--color-text-3);
      font-size: 13px;

      &.fail-reason {
        color: rgb(var(--red-6));
        word-break: break-all;
      }
    }
  }
</style>
