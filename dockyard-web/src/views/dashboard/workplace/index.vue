<template>
  <div class="workplace">
    <!-- 指标卡工具栏：显隐配置 + 恢复默认 -->
    <div class="stat-toolbar">
      <a-popover trigger="click" position="br">
        <a-button size="mini" type="text">
          <template #icon><icon-settings /></template>
          {{ t('dashboard.workplace.customize') }}
        </a-button>
        <template #content>
          <div class="stat-setting">
            <a-checkbox
              v-for="k in STAT_KEYS"
              :key="k"
              :model-value="!statHidden.includes(k)"
              @change="toggleStat(k)"
            >
              {{ t(STAT_LABEL[k]) }}
            </a-checkbox>
            <a-button size="mini" type="text" long @click="resetStatLayout">
              {{ t('dashboard.workplace.resetLayout') }}
            </a-button>
          </div>
        </template>
      </a-popover>
      <span class="stat-tip">{{ t('dashboard.workplace.dragTip') }}</span>
    </div>

    <!-- 统计卡片（可拖拽排序 + 显隐） -->
    <a-grid :cols="24" :col-gap="16" :row-gap="16" class="stat-grid">
      <a-grid-item
        v-for="k in visibleStatCards"
        :key="k"
        :span="{ xs: 24, sm: 12, lg: 6 }"
        draggable="true"
        @dragstart="onDragStart(k)"
        @dragend="dragKey = null"
        @dragover.prevent
        @drop="onDrop(k)"
      >
        <a-card
          class="general-card stat-card"
          :class="{ 'stat-dragging': dragKey === k }"
        >
          <template v-if="statsLoading">
            <a-skeleton
              active
              :paragraph="{ rows: 2, width: ['40%', '70%'] }"
            />
          </template>
          <template v-else>
            <div class="stat-label">{{ t(STAT_LABEL[k]) }}</div>
            <a-statistic
              :value="animatedValues[k]"
              show-group-separator
              :value-style="statStyle(k)"
            />
          </template>
          <div v-if="k === 'active' && !statsLoading" class="stat-sub">
            <router-link to="/deploy/list">{{
              t('dashboard.workplace.goDeploy')
            }}</router-link>
            <span v-if="stats.pendingApproval" class="pending-approval">
              {{
                t('dashboard.workplace.pendingApproval', {
                  count: stats.pendingApproval,
                })
              }}
            </span>
          </div>
        </a-card>
      </a-grid-item>
    </a-grid>

    <!-- 关注服务（localStorage 持久化，快速部署/编辑入口） -->
    <a-card
      class="general-card fav-card"
      :title="t('dashboard.workplace.favTitle')"
    >
      <template #extra>
        <a-select
          v-model="favPick"
          size="small"
          allow-clear
          :placeholder="t('dashboard.workplace.favAdd')"
          style="width: 220px; max-width: 100%"
          @change="onFavAdd"
        >
          <a-option v-for="svc in favCandidates" :key="svc.id" :value="svc.id">
            {{ svc.displayName || svc.name }}
          </a-option>
        </a-select>
      </template>
      <div v-if="favServices.length" class="fav-grid">
        <div v-for="svc in favServices" :key="svc.id" class="fav-item">
          <span class="fav-name" :title="svc.displayName || svc.name">{{
            svc.displayName || svc.name
          }}</span>
          <StatusTag
            v-if="lastStatusOf(svc.name)"
            kind="task"
            :value="lastStatusOf(svc.name)"
          />
          <span class="fav-actions">
            <a-button size="mini" type="text" @click="goDeploy(svc.name)">
              {{ t('dashboard.workplace.favDeploy') }}
            </a-button>
            <a-button size="mini" type="text" @click="goService(svc.name)">
              {{ t('dashboard.workplace.favEdit') }}
            </a-button>
            <icon-close class="fav-remove" @click="removeFav(svc.id)" />
          </span>
        </div>
      </div>
      <EmptyState
        v-else
        size="small"
        :title="t('dashboard.workplace.favEmpty')"
        :description="t('dashboard.workplace.favEmptyDesc')"
      />
    </a-card>

    <!-- 趋势 + 质量概览 -->
    <a-grid :cols="24" :col-gap="16" :row-gap="16" class="chart-grid">
      <a-grid-item :span="{ xs: 24, lg: 16 }">
        <a-card
          class="general-card chart-card"
          :title="t('dashboard.workplace.trendTitle', { window: windowLabel })"
        >
          <template #extra>
            <a-radio-group
              v-model="days"
              type="button"
              size="small"
              @change="onDaysChange"
            >
              <a-radio :value="1">{{
                t('dashboard.workplace.rangeToday')
              }}</a-radio>
              <a-radio :value="7">{{
                t('dashboard.workplace.range7')
              }}</a-radio>
              <a-radio :value="30">{{
                t('dashboard.workplace.range30')
              }}</a-radio>
            </a-radio-group>
          </template>
          <a-skeleton v-if="statsLoading" active :paragraph="{ rows: 5 }" />
          <div v-show="!statsLoading">
            <div class="chart-legend-row">
              <div class="chart-legend">
                <span class="legend-item">
                  <span class="legend-dot" style="background: #00b42a"></span>
                  {{ t('dashboard.workplace.success') }}
                </span>
                <span class="legend-item">
                  <span class="legend-dot" style="background: #f53f3f"></span>
                  {{ t('dashboard.workplace.failed') }}
                </span>
              </div>
            </div>
            <div v-if="hasTrendData" class="chart-container">
              <Chart :option="trendChartOption" :auto-resize="true" />
            </div>
            <EmptyState
              v-else
              class="chart-empty-wrapper"
              size="small"
              :title="t('dashboard.workplace.noTrend', { window: windowLabel })"
            />
          </div>
        </a-card>
      </a-grid-item>
      <a-grid-item :span="{ xs: 24, lg: 8 }">
        <a-card
          class="general-card quality-card"
          :title="
            t('dashboard.workplace.qualityTitle', { window: windowLabel })
          "
        >
          <a-skeleton v-if="statsLoading" active :paragraph="{ rows: 5 }" />
          <template v-else>
            <div class="quality-row">
              <span class="quality-label">{{
                t('dashboard.workplace.successRate')
              }}</span>
              <span
                class="quality-value"
                :style="{
                  color:
                    stats.successRate >= 90
                      ? 'rgb(var(--green-6))'
                      : stats.successRate >= 70
                      ? 'rgb(var(--orange-6))'
                      : 'rgb(var(--red-6))',
                }"
              >
                {{ stats.successRate }}%
              </span>
            </div>
            <div class="quality-row">
              <span class="quality-label">{{
                t('dashboard.workplace.avgCost')
              }}</span>
              <span class="quality-value">{{
                formatCost(stats.avgCostMs)
              }}</span>
            </div>
            <div class="quality-subtitle">{{
              t('dashboard.workplace.topFailed')
            }}</div>
            <EmptyState
              v-if="!stats.topFailedServices.length"
              size="small"
              :title="
                t('dashboard.workplace.noFailed', { window: windowLabel })
              "
            />
            <div v-else class="failed-list">
              <div
                v-for="item in stats.topFailedServices"
                :key="item.serviceName"
                class="failed-item"
              >
                <span class="failed-name" :title="item.serviceName">{{
                  item.serviceName
                }}</span>
                <a-tag color="red" size="small">{{ item.failed }}</a-tag>
              </div>
            </div>
          </template>
        </a-card>
      </a-grid-item>
    </a-grid>

    <!-- 服务器资源趋势（近 24 小时） -->
    <a-card
      class="general-card res-card"
      :title="t('dashboard.workplace.resourceTitle')"
    >
      <template #extra>
        <a-select
          v-model="resServerId"
          size="small"
          style="width: 200px; max-width: 100%"
        >
          <a-option v-for="s in resServers" :key="s.id" :value="s.id">{{
            s.name
          }}</a-option>
        </a-select>
      </template>
      <a-spin :loading="resLoading" style="width: 100%">
        <div v-if="resHistory.length" class="res-chart">
          <Chart :option="resChartOption" :auto-resize="true" />
        </div>
        <EmptyState
          v-else
          size="small"
          :title="t('dashboard.workplace.noResource')"
          :description="t('dashboard.workplace.noResourceDesc')"
        />
      </a-spin>
    </a-card>

    <!-- 服务健康巡检 -->
    <a-card
      class="general-card patrol-card"
      :title="t('dashboard.workplace.patrolTitle')"
    >
      <template #extra>
        <a-button
          v-if="has(['monitor:edit'])"
          size="small"
          type="outline"
          :loading="patrolRunning"
          @click="onRunPatrol"
        >
          <template #icon><icon-play-arrow /></template>
          {{ t('dashboard.workplace.patrolRun') }}
        </a-button>
      </template>
      <a-spin :loading="patrolLoading" style="width: 100%">
        <div v-if="patrolLatest.length" class="patrol-grid">
          <div
            v-for="item in patrolLatest"
            :key="item.serviceId"
            class="patrol-item"
          >
            <span class="patrol-name" :title="item.serviceName || ''">{{
              item.serviceName
            }}</span>
            <span class="patrol-server">{{ item.serverName || '-' }}</span>
            <a-tag :color="patrolColor(item.status)" size="small">{{
              patrolLabel(item.status)
            }}</a-tag>
            <a-tooltip
              v-if="item.status === 'unhealthy'"
              :content="item.message || ''"
            >
              <icon-exclamation-circle-fill class="patrol-warn" />
            </a-tooltip>
            <span class="patrol-time">{{ item.checkedAt?.slice(5, 16) }}</span>
          </div>
        </div>
        <EmptyState
          v-else
          size="small"
          :title="t('dashboard.workplace.noPatrol')"
          :description="t('dashboard.workplace.noPatrolDesc')"
        />
      </a-spin>
    </a-card>

    <!-- 最近任务 -->
    <a-card
      class="general-card recent-card"
      :title="t('dashboard.workplace.recentTasks')"
    >
      <a-table
        :data="recentTasks"
        :loading="tableLoading"
        :pagination="false"
        :scroll="{ x: 850 }"
      >
        <template #columns>
          <a-table-column
            :title="t('dashboard.workplace.colServer')"
            data-index="serverName"
            :width="130"
          />
          <a-table-column
            :title="t('dashboard.workplace.colService')"
            data-index="serviceName"
            :width="180"
          />
          <a-table-column
            :title="t('dashboard.workplace.colTag')"
            data-index="deployTag"
            :width="120"
          />
          <a-table-column
            :title="t('dashboard.workplace.colStatus')"
            :width="100"
          >
            <template #cell="{ record }">
              <StatusTag kind="task" :value="record.status" />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('dashboard.workplace.colTriggerBy')"
            data-index="triggerBy"
            :width="100"
          />
          <a-table-column
            :title="t('dashboard.workplace.colCreatedAt')"
            data-index="createdAt"
            :width="170"
          />
        </template>
      </a-table>
    </a-card>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { useRouter } from 'vue-router';
  import { Message } from '@arco-design/web-vue';
  import {
    pageTasks,
    fetchDeployStats,
    type DeployStats,
    type TaskItem,
  } from '@/api/deploy';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import type { Id } from '@/api/id';
  import { formatCost } from '@/utils';
  import { pageServers, type ServerItem } from '@/api/server';
  import { fetchMetricHistory, type MonitorMetric } from '@/api/monitor';
  import { listPatrolLogs, runPatrol, type PatrolItem } from '@/api/patrol';
  import { Chart } from '@/components';
  import usePermission from '@/hooks/permission';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import useThemes from '@/hooks/themes';

  const { t } = useI18n();
  const { has } = usePermission();
  const { isDark } = useThemes();
  const router = useRouter();
  const statsLoading = ref(false);
  const tableLoading = ref(false);
  // 统计时间窗：1=今日、7=近 7 天、30=近 30 天
  const days = ref(7);
  const recentTasks = ref<TaskItem[]>([]);

  const stats = reactive<DeployStats>({
    todayTotal: 0,
    todaySuccess: 0,
    todayFailed: 0,
    active: 0,
    pendingApproval: 0,
    successRate: 0,
    avgCostMs: 0,
    trend: [],
    topFailedServices: [],
  });

  // ---------- 指标卡布局：拖拽排序 + 显隐（localStorage 持久化） ----------
  type StatKey = 'todayTotal' | 'todaySuccess' | 'todayFailed' | 'active';
  const STAT_KEYS: StatKey[] = [
    'todayTotal',
    'todaySuccess',
    'todayFailed',
    'active',
  ];
  const STAT_LABEL: Record<StatKey, string> = {
    todayTotal: 'dashboard.workplace.todayTotal',
    todaySuccess: 'dashboard.workplace.todaySuccess',
    todayFailed: 'dashboard.workplace.todayFailed',
    active: 'dashboard.workplace.activeTasks',
  };
  const LAYOUT_KEY = 'workplace.statLayout';
  const statOrder = ref<StatKey[]>([...STAT_KEYS]);
  const statHidden = ref<StatKey[]>([]);
  const dragKey = ref<StatKey | null>(null);

  const loadLayout = () => {
    try {
      const raw = localStorage.getItem(LAYOUT_KEY);
      if (!raw) {
        return;
      }
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed.order)) {
        statOrder.value = parsed.order.filter((k: StatKey) =>
          STAT_KEYS.includes(k)
        );
      }
      if (Array.isArray(parsed.hidden)) {
        statHidden.value = parsed.hidden.filter((k: StatKey) =>
          STAT_KEYS.includes(k)
        );
      }
    } catch {
      // 解析失败时保持默认布局
    }
  };

  const saveLayout = () => {
    localStorage.setItem(
      LAYOUT_KEY,
      JSON.stringify({ order: statOrder.value, hidden: statHidden.value })
    );
  };

  const visibleStatCards = computed(() =>
    statOrder.value.filter((k) => !statHidden.value.includes(k))
  );

  const statValue = (k: StatKey): number => {
    if (k === 'todayTotal') {
      return stats.todayTotal;
    }
    if (k === 'todaySuccess') {
      return stats.todaySuccess;
    }
    if (k === 'todayFailed') {
      return stats.todayFailed;
    }
    return stats.active;
  };

  // ---------- 数字滚动动效：值变化时 rAF 补间过渡 ----------
  const animatedValues = reactive<Record<StatKey, number>>({
    todayTotal: 0,
    todaySuccess: 0,
    todayFailed: 0,
    active: 0,
  });
  const rafIds: Partial<Record<StatKey, number>> = {};

  /** 尊重系统减弱动效偏好：开启减弱动效时直接赋值，不做补间 */
  const tweenTo = (k: StatKey, target: number) => {
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      animatedValues[k] = target;
      return;
    }
    const from = animatedValues[k];
    if (from === target) {
      return;
    }
    if (rafIds[k]) {
      cancelAnimationFrame(rafIds[k]!);
    }
    const duration = 600;
    const startTime = performance.now();
    const step = (now: number) => {
      const progress = Math.min(1, (now - startTime) / duration);
      const eased = 1 - (1 - progress) ** 3;
      animatedValues[k] = Math.round(from + (target - from) * eased);
      if (progress < 1) {
        rafIds[k] = requestAnimationFrame(step);
      } else {
        delete rafIds[k];
      }
    };
    rafIds[k] = requestAnimationFrame(step);
  };

  watch(
    () => [
      stats.todayTotal,
      stats.todaySuccess,
      stats.todayFailed,
      stats.active,
    ],
    () => {
      STAT_KEYS.forEach((k) => tweenTo(k, statValue(k)));
    }
  );

  onUnmounted(() => {
    STAT_KEYS.forEach((k) => {
      if (rafIds[k]) {
        cancelAnimationFrame(rafIds[k]!);
      }
    });
  });

  const statStyle = (k: StatKey): Record<string, string> | undefined => {
    if (k === 'todaySuccess') {
      return { color: 'rgb(var(--green-6))' };
    }
    if (k === 'todayFailed') {
      return { color: 'rgb(var(--red-6))' };
    }
    return undefined;
  };

  /** 切换指标卡显隐（复选框点击） */
  const toggleStat = (k: StatKey) => {
    const set = new Set(statHidden.value);
    if (set.has(k)) {
      set.delete(k);
    } else {
      set.add(k);
    }
    statHidden.value = [...set];
    saveLayout();
  };

  const resetStatLayout = () => {
    statOrder.value = [...STAT_KEYS];
    statHidden.value = [];
    saveLayout();
  };

  const onDragStart = (k: StatKey) => {
    dragKey.value = k;
  };

  /** 拖拽释放：将拖拽卡移动到目标卡位置 */
  const onDrop = (target: StatKey) => {
    const from = dragKey.value;
    dragKey.value = null;
    if (!from || from === target) {
      return;
    }
    const arr = [...statOrder.value];
    const fromIdx = arr.indexOf(from);
    const toIdx = arr.indexOf(target);
    if (fromIdx < 0 || toIdx < 0) {
      return;
    }
    arr.splice(fromIdx, 1);
    arr.splice(toIdx, 0, from);
    statOrder.value = arr;
    saveLayout();
  };

  /** 当前时间窗的展示文案，用于趋势/质量卡片标题插值 */
  const windowLabel = computed(() => {
    if (days.value === 1) {
      return t('dashboard.workplace.windowToday');
    }
    if (days.value === 30) {
      return t('dashboard.workplace.window30');
    }
    return t('dashboard.workplace.window7');
  });

  const hasTrendData = computed(() =>
    stats.trend.some((item) => item.success + item.failed > 0)
  );

  /** 趋势图：坐标轴/分割线颜色跟随明暗主题 */
  const trendChartOption = computed(() => {
    const axisLineColor = isDark.value ? '#4e5969' : '#e5e6eb';
    const splitLineColor = isDark.value ? '#3d3d3f' : '#e5e6eb';
    return {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { show: false },
      grid: {
        left: '3%',
        right: '4%',
        bottom: '3%',
        top: '8%',
        containLabel: true,
      },
      xAxis: {
        type: 'category',
        data: stats.trend.map((item) => item.date.slice(5)),
        axisLine: { lineStyle: { color: axisLineColor } },
        axisTick: { show: false },
        axisLabel: { color: '#86909c' },
      },
      yAxis: {
        type: 'value',
        minInterval: 1,
        axisLabel: { color: '#86909c' },
        splitLine: { lineStyle: { type: 'dashed', color: splitLineColor } },
      },
      series: [
        {
          name: t('dashboard.workplace.success'),
          type: 'bar',
          stack: 'total',
          data: stats.trend.map((item) => item.success),
          barMaxWidth: 24,
          itemStyle: { color: '#00b42a', borderRadius: [2, 2, 0, 0] },
        },
        {
          name: t('dashboard.workplace.failed'),
          type: 'bar',
          stack: 'total',
          data: stats.trend.map((item) => item.failed),
          barMaxWidth: 24,
          itemStyle: { color: '#f53f3f', borderRadius: [2, 2, 0, 0] },
        },
      ],
    };
  });

  /** 统计加载：按当前时间窗向服务端聚合请求，切换窗口仅刷新图表/质量区 */
  const loadStats = async () => {
    statsLoading.value = true;
    try {
      const statsRes = await fetchDeployStats(days.value);
      if (statsRes.data) {
        Object.assign(stats, statsRes.data);
      }
    } catch {
      // 请求层已统一提示
    } finally {
      statsLoading.value = false;
    }
  };

  /** 最近任务加载：与统计窗口无关，独立加载 */
  // ---------- 关注服务（localStorage 持久化，快速部署/编辑入口） ----------
  const FAV_KEY = 'workplace.favServices';
  const favIds = ref<string[]>([]);
  const favPick = ref<number | undefined>(undefined);
  const enabledServices = ref<ServiceItem[]>([]);
  // 服务 ID 为 19 位雪花 ID，运行时恒为字符串：favIds 全程按 string 存，
  // 与 API 对象比较用 String() 归一；若 Number() 会丢精度且与字符串 ID 永不相等（关注列表静默失效）
  const favServices = computed(() =>
    favIds.value
      .map((id) => enabledServices.value.find((svc) => String(svc.id) === id))
      .filter((svc): svc is ServiceItem => Boolean(svc))
  );
  const favCandidates = computed(() =>
    enabledServices.value.filter(
      (svc) => !favIds.value.includes(String(svc.id))
    )
  );

  const loadFavs = () => {
    try {
      const raw = localStorage.getItem(FAV_KEY);
      // String() 归一历史脏数据（旧版可能存了被 Number 截断后的值），避免异常类型流入
      favIds.value = raw
        ? (JSON.parse(raw) as unknown[]).map((v) => String(v))
        : [];
    } catch {
      favIds.value = [];
    }
  };
  const persistFavs = () =>
    localStorage.setItem(FAV_KEY, JSON.stringify(favIds.value));
  /** 参数类型与 a-select change 回调对齐，ID 一律按字符串入库 */
  const onFavAdd = (
    id?:
      | string
      | number
      | boolean
      | Record<string, any>
      | (string | number | boolean | Record<string, any>)[]
  ) => {
    const strId = id == null ? '' : String(id);
    if (strId && !favIds.value.includes(strId)) {
      favIds.value.push(strId);
      persistFavs();
    }
    favPick.value = undefined;
  };
  const removeFav = (id: Id) => {
    favIds.value = favIds.value.filter((value) => value !== String(id));
    persistFavs();
  };
  /** 关注服务的最近一次部署状态（从最近任务中取，最近任务已含 10 条） */
  const lastStatusOf = (name: string) =>
    recentTasks.value.find((task) => task.serviceName === name)?.status || '';
  const goDeploy = (name: string) =>
    router.push({
      path: '/deploy/list',
      query: { action: 'create', serviceName: name },
    });
  const goService = (name: string) =>
    router.push({ path: '/service/list', query: { name } });

  const loadEnabledServices = async () => {
    try {
      const { data } = await listEnabledServices();
      enabledServices.value = data || [];
    } catch {
      // 请求层已统一提示
    }
  };

  const loadRecentTasks = async () => {
    tableLoading.value = true;
    try {
      const taskRes = await pageTasks({ pageNum: 1, pageSize: 10 });
      recentTasks.value = taskRes.data?.list || [];
    } catch {
      // 请求层已统一提示
    } finally {
      tableLoading.value = false;
    }
  };

  const onDaysChange = () => {
    loadStats();
  };

  // ---------- 服务器资源趋势（近 24 小时，复用 /monitor/history 定时采样） ----------
  const resServers = ref<ServerItem[]>([]);
  const resServerId = ref<Id | undefined>(undefined);
  const resHistory = ref<MonitorMetric[]>([]);
  const resLoading = ref(false);

  const loadResourceServers = async () => {
    try {
      const res = await pageServers({ pageNum: 1, pageSize: 100, status: 1 });
      // 含平台本机内置记录：本机资源采集由后端本地执行，可正常查看趋势
      resServers.value = res.data?.list || [];
      resServerId.value = resServers.value[0]?.id;
    } catch {
      // 请求层已统一提示
    }
  };

  const loadResourceTrend = async () => {
    if (!resServerId.value) {
      resHistory.value = [];
      return;
    }
    resLoading.value = true;
    try {
      const now = Date.now();
      const res = await fetchMetricHistory({
        serverId: resServerId.value,
        beginTime: now - 24 * 3600 * 1000,
        endTime: now,
        limit: 500,
      });
      resHistory.value = res.data || [];
    } catch {
      resHistory.value = [];
    } finally {
      resLoading.value = false;
    }
  };

  watch(resServerId, () => {
    loadResourceTrend();
  });

  /** 资源趋势迷你图：CPU/内存/磁盘三线，同 server-monitor 趋势配色 */
  const resChartOption = computed(() => {
    const axisLineColor = isDark.value ? '#4e5969' : '#e5e6eb';
    const splitLineColor = isDark.value ? '#3d3d3f' : '#e5e6eb';
    return {
      tooltip: {
        trigger: 'axis',
        valueFormatter: (val: unknown) =>
          val == null ? '-' : `${Number(Number(val).toFixed(1))}%`,
      },
      legend: {
        data: [t('monitor.cpu'), t('monitor.mem'), t('monitor.disk')],
        textStyle: { color: '#86909c' },
      },
      grid: {
        left: '3%',
        right: '4%',
        bottom: '3%',
        top: '14%',
        containLabel: true,
      },
      xAxis: {
        type: 'category',
        boundaryGap: false,
        data: resHistory.value.map((m) =>
          m.collectedAt ? m.collectedAt.slice(5, 16) : ''
        ),
        axisLine: { lineStyle: { color: axisLineColor } },
        axisLabel: { color: '#86909c' },
      },
      yAxis: {
        type: 'value',
        max: 100,
        axisLabel: { color: '#86909c', formatter: '{value}%' },
        splitLine: { lineStyle: { type: 'dashed', color: splitLineColor } },
      },
      series: [
        {
          name: t('monitor.cpu'),
          type: 'line',
          smooth: true,
          showSymbol: false,
          data: resHistory.value.map((m) => m.cpuPercent ?? null),
          itemStyle: { color: '#165dff' },
        },
        {
          name: t('monitor.mem'),
          type: 'line',
          smooth: true,
          showSymbol: false,
          data: resHistory.value.map((m) => m.memPercent ?? null),
          itemStyle: { color: '#00b42a' },
        },
        {
          name: t('monitor.disk'),
          type: 'line',
          smooth: true,
          showSymbol: false,
          data: resHistory.value.map((m) => m.diskPercent ?? null),
          itemStyle: { color: '#ff7d00' },
        },
      ],
    };
  });

  // ---------- 服务健康巡检（每服务展示最近一次巡检结果） ----------
  const patrolLoading = ref(false);
  const patrolRunning = ref(false);
  const patrolLatest = ref<PatrolItem[]>([]);

  const loadPatrol = async () => {
    patrolLoading.value = true;
    try {
      const { data } = await listPatrolLogs({ limit: 200 });
      // 按服务去重保留最近一次（接口已按时间倒序）
      // 键按字符串存：服务 ID 为雪花 ID，运行时是 string，number 键会永远 miss
      const latest = new Map<string, PatrolItem>();
      (data || []).forEach((item) => {
        const key = String(item.serviceId);
        if (!latest.has(key)) {
          latest.set(key, item);
        }
      });
      patrolLatest.value = [...latest.values()];
    } catch {
      patrolLatest.value = [];
    } finally {
      patrolLoading.value = false;
    }
  };

  const onRunPatrol = async () => {
    patrolRunning.value = true;
    try {
      await runPatrol();
      Message.success(t('dashboard.workplace.patrolRunSuccess'));
      loadPatrol();
    } catch {
      // 请求层已统一提示
    } finally {
      patrolRunning.value = false;
    }
  };

  const patrolLabel = (status: string) => {
    if (status === 'healthy') {
      return t('dashboard.workplace.patrolHealthy');
    }
    if (status === 'unhealthy') {
      return t('dashboard.workplace.patrolUnhealthy');
    }
    return t('dashboard.workplace.patrolSkipped');
  };

  const patrolColor = (status: string) => {
    if (status === 'healthy') {
      return 'green';
    }
    if (status === 'unhealthy') {
      return 'red';
    }
    return 'gray';
  };

  onMounted(() => {
    loadLayout();
    loadFavs();
    loadStats();
    loadRecentTasks();
    loadResourceServers();
    loadPatrol();
    loadEnabledServices();
  });
</script>

<style scoped lang="less">
  .workplace {
    .stat-toolbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-bottom: 8px;
    }

    .stat-tip {
      color: var(--color-text-4);
      font-size: 12px;
    }

    .stat-setting {
      display: flex;
      flex-direction: column;
      gap: 8px;
      min-width: 150px;
      padding: 4px;
    }

    .stat-grid {
      margin-bottom: 16px;
    }

    .stat-card {
      height: 100%;
      cursor: grab;

      &:active {
        cursor: grabbing;
      }

      .stat-label {
        margin-bottom: 4px;
        color: var(--color-text-3);
        font-size: 13px;
      }

      .stat-sub {
        display: flex;
        gap: 12px;
        align-items: center;
        margin-top: 8px;
        color: var(--color-text-3);
        font-size: 12px;

        .pending-approval {
          color: rgb(var(--orange-6));
        }
      }
    }

    .stat-card.stat-dragging {
      opacity: 0.5;
    }

    .chart-grid {
      margin-bottom: 16px;
    }

    .chart-card,
    .quality-card {
      height: 100%;
    }

    .chart-legend-row {
      display: flex;
      justify-content: flex-end;
      margin-bottom: 8px;

      .chart-legend {
        display: flex;
        gap: 16px;

        .legend-item {
          display: flex;
          gap: 4px;
          align-items: center;
          color: var(--color-text-2);
          font-size: 12px;
        }
      }
    }

    .legend-dot {
      display: inline-block;
      width: 8px;
      height: 8px;
      border-radius: 50%;
    }

    .chart-container {
      height: 300px;
    }

    .res-card {
      margin-bottom: 16px;

      .res-chart {
        height: 260px;
      }
    }

    .fav-card {
      margin-bottom: 16px;

      .fav-grid {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
        gap: 8px;
      }

      .fav-item {
        display: flex;
        gap: 8px;
        align-items: center;
        padding: 6px 10px;
        font-size: 12px;
        background-color: var(--color-fill-1);
        border-radius: 4px;

        .fav-name {
          max-width: 160px;
          overflow: hidden;
          color: var(--color-text-1);
          font-weight: 500;
          white-space: nowrap;
          text-overflow: ellipsis;
        }

        .fav-actions {
          display: flex;
          gap: 0;
          align-items: center;
          margin-left: auto;
        }

        .fav-remove {
          flex-shrink: 0;
          color: var(--color-text-3);
          cursor: pointer;

          &:hover {
            color: rgb(var(--red-6));
          }
        }
      }
    }

    .patrol-card {
      margin-bottom: 16px;

      .patrol-grid {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
        gap: 8px;
      }

      .patrol-item {
        display: flex;
        gap: 8px;
        align-items: center;
        padding: 6px 10px;
        font-size: 12px;
        background-color: var(--color-fill-1);
        border-radius: 4px;

        .patrol-name {
          max-width: 130px;
          overflow: hidden;
          color: var(--color-text-1);
          font-weight: 500;
          white-space: nowrap;
          text-overflow: ellipsis;
        }

        .patrol-server {
          max-width: 90px;
          overflow: hidden;
          color: var(--color-text-3);
          white-space: nowrap;
          text-overflow: ellipsis;
        }

        .patrol-warn {
          color: rgb(var(--red-6));
        }

        .patrol-time {
          margin-left: auto;
          color: var(--color-text-4);
        }
      }
    }

    .chart-empty-wrapper {
      display: flex;
      align-items: center;
      justify-content: center;
      height: 300px;
    }

    .quality-row {
      display: flex;
      align-items: baseline;
      justify-content: space-between;
      padding: 8px 0;
      border-bottom: 1px solid var(--color-border-2);

      .quality-label {
        color: var(--color-text-3);
        font-size: 13px;
      }

      .quality-value {
        font-weight: 600;
        font-size: 22px;
        font-variant-numeric: tabular-nums;
      }
    }

    .quality-subtitle {
      margin: 16px 0 8px;
      color: var(--color-text-3);
      font-size: 13px;
    }

    .failed-list {
      display: flex;
      flex-direction: column;
      gap: 6px;

      .failed-item {
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 4px 8px;
        background-color: var(--color-fill-1);
        border-radius: 4px;

        .failed-name {
          overflow: hidden;
          font-size: 13px;
          white-space: nowrap;
          text-overflow: ellipsis;
        }
      }
    }

    .recent-card {
      :deep(.arco-table-th) {
        background-color: var(--color-fill-1);
      }
    }
  }
</style>
