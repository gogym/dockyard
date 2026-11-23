<template>
  <a-drawer
    :visible="visible"
    :title="`${t('monitor.title')}${serverName ? ' - ' + serverName : ''}`"
    :width="720"
    :footer="false"
    unmount-on-close
    @cancel="onClose"
  >
    <div class="server-monitor">
      <div class="toolbar">
        <a-space>
          <a-select
            v-model="rangeHours"
            style="width: 160px"
            @change="loadHistory"
          >
            <a-option :value="1">{{ t('monitor.range1h') }}</a-option>
            <a-option :value="6">{{ t('monitor.range6h') }}</a-option>
            <a-option :value="24">{{ t('monitor.range24h') }}</a-option>
            <a-option :value="168">{{ t('monitor.range7d') }}</a-option>
          </a-select>
          <span class="collect-time">{{
            realtime.collectedAt
              ? `${t('monitor.collectedAt')} ${realtime.collectedAt}`
              : ''
          }}</span>
        </a-space>
        <a-button type="primary" :loading="refreshing" @click="refresh">
          <template #icon><icon-sync /></template>
          {{ t('monitor.refresh') }}
        </a-button>
      </div>

      <a-alert
        v-if="realtime.message"
        type="warning"
        style="margin-bottom: 16px"
      >
        {{ realtime.message }}
      </a-alert>

      <!-- 实时仪表盘：CPU / 内存水位 -->
      <div class="gauges">
        <div class="gauge">
          <a-tooltip position="top">
            <template #content>
              <div class="cpu-tip">
                <div>{{ t('monitor.cpuModel') }}{{ cpuModelText }}</div>
                <div>{{ t('monitor.cpuCoresLabel') }}{{ cpuCoresText }}</div>
                <div>{{ t('monitor.cpuFreq') }}{{ cpuFreqText }}</div>
              </div>
            </template>
            <a-progress
              type="circle"
              :percent="(realtime.cpuPercent || 0) / 100"
              :color="gaugeColor(realtime.cpuPercent)"
              :width="130"
            >
              <template #text>{{ fmtPercent(realtime.cpuPercent) }}</template>
            </a-progress>
          </a-tooltip>
          <div class="gauge-label">
            {{ t('monitor.cpu') }}
            <span class="gauge-sub">{{ cpuSubText }}</span>
          </div>
        </div>
        <div class="gauge">
          <a-progress
            type="circle"
            :percent="(realtime.memPercent || 0) / 100"
            :color="gaugeColor(realtime.memPercent)"
            :width="130"
          >
            <template #text>{{ fmtPercent(realtime.memPercent) }}</template>
          </a-progress>
          <div class="gauge-label">
            {{ t('monitor.mem') }}
            <span class="gauge-sub">{{ memText }}</span>
          </div>
        </div>
        <div class="gauge">
          <a-progress
            type="circle"
            :percent="(realtime.diskPercent || 0) / 100"
            :color="gaugeColor(realtime.diskPercent)"
            :width="130"
          >
            <template #text>{{ fmtPercent(realtime.diskPercent) }}</template>
          </a-progress>
          <div class="gauge-label">
            {{ t('monitor.disk') }}
            <span class="gauge-sub">{{ diskText }}</span>
          </div>
        </div>
        <div class="gauge">
          <a-tooltip :content="t('monitor.loadHint')" position="top">
            <a-progress
              type="circle"
              :percent="loadPercent"
              :color="gaugeColor(loadPercent * 100)"
              :width="130"
            >
              <template #text>
                <span class="load-value">{{ loadText }}</span>
              </template>
            </a-progress>
          </a-tooltip>
          <div class="gauge-label">
            {{ t('monitor.load') }}
            <span class="gauge-sub">{{ loadSubText }}</span>
          </div>
        </div>
      </div>

      <!-- 历史曲线 -->
      <div class="history">
        <div class="history-title">
          {{ t('monitor.historyTitle') }}
          <a-tooltip position="top" :content="t('monitor.loadSeriesHint')">
            <icon-question-circle class="history-hint" />
          </a-tooltip>
        </div>
        <a-spin :loading="historyLoading" style="width: 100%">
          <div v-if="history.length" class="chart-container">
            <Chart :option="chartOption" :auto-resize="true" />
          </div>
          <EmptyState
            v-else
            size="small"
            :title="t('monitor.noHistory')"
            :description="t('monitor.noHistoryDesc')"
          />
        </a-spin>
      </div>
    </div>
  </a-drawer>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Chart } from '@/components';
  import EmptyState from '@/components/empty-state/index.vue';
  import useThemes from '@/hooks/themes';
  import {
    fetchRealtimeMetric,
    fetchMetricHistory,
    type MonitorMetric,
  } from '@/api/monitor';
  import type { Id } from '@/api/id';

  const props = defineProps<{
    visible: boolean;
    serverId: Id | null;
    serverName?: string;
  }>();
  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
  }>();

  const { t } = useI18n();
  const { isDark } = useThemes();

  const refreshing = ref(false);
  const historyLoading = ref(false);
  const rangeHours = ref(6);
  const history = ref<MonitorMetric[]>([]);
  const realtime = reactive<MonitorMetric>({ serverId: 0, success: false });

  const formatBytes = (bytes?: number | null): string => {
    if (bytes == null || bytes <= 0) {
      return '-';
    }
    const units = ['B', 'KB', 'MB', 'GB', 'TB', 'PB'];
    let value = bytes;
    let i = 0;
    while (value >= 1024 && i < units.length - 1) {
      value /= 1024;
      i += 1;
    }
    return `${value.toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
  };

  const memText = computed(() =>
    realtime.memTotal
      ? `${formatBytes(realtime.memUsed)} / ${formatBytes(realtime.memTotal)}`
      : ''
  );
  const diskText = computed(() =>
    realtime.diskTotal
      ? `${formatBytes(realtime.diskUsed)} / ${formatBytes(realtime.diskTotal)}`
      : ''
  );

  const gaugeColor = (percent?: number | null) => {
    const p = percent || 0;
    if (p >= 90) {
      return '#f53f3f';
    }
    if (p >= 70) {
      return '#ff7d00';
    }
    return '#00b42a';
  };

  // 仪表盘百分比文本：消除后端浮点误差（如 6.280000000000001 -> 6.3），最多保留 1 位小数且去掉尾随 0
  const fmtPercent = (percent?: number | null): string => {
    const n = Number(percent) || 0;
    return `${Number(n.toFixed(1))}%`;
  };

  // 负载：圆环按 负载 ÷ CPU 核数 表示饱和度（无核数时留空），中心仍显示负载数值
  const loadPercent = computed(() => {
    const cores = realtime.cpuCores || 0;
    const load = realtime.loadAvg;
    if (cores <= 0 || load == null) {
      return 0;
    }
    return Math.min(1, load / cores);
  });

  /** 历史负载饱和度百分比：负载÷核数（历史记录缺失核数时退回实时采集值） */
  const loadSaturation = (m: MonitorMetric): number | null => {
    const cores = m.cpuCores ?? realtime.cpuCores;
    if (!cores || cores <= 0 || m.loadAvg == null) {
      return null;
    }
    return Math.min(100, (m.loadAvg / cores) * 100);
  };
  const loadText = computed(() =>
    realtime.loadAvg != null ? realtime.loadAvg.toFixed(2) : '-'
  );
  const loadSubText = computed(() => {
    const parts: string[] = [];
    if (realtime.os) {
      parts.push(realtime.os);
    }
    if (realtime.cpuCores && realtime.cpuCores > 0) {
      parts.push(t('monitor.cores', { n: realtime.cpuCores }));
    }
    return parts.join(' · ') || '-';
  });

  // CPU：子标签显示核数；悬停详情显示型号 / 核心数 / 主频
  const cpuSubText = computed(() =>
    realtime.cpuCores && realtime.cpuCores > 0
      ? t('monitor.cores', { n: realtime.cpuCores })
      : ''
  );
  const cpuModelText = computed(
    () => realtime.cpuModel || t('monitor.cpuUnknown')
  );
  const cpuCoresText = computed(() =>
    realtime.cpuCores && realtime.cpuCores > 0
      ? String(realtime.cpuCores)
      : t('monitor.cpuUnknown')
  );
  const cpuFreqText = computed(() =>
    realtime.cpuMhz && realtime.cpuMhz > 0
      ? `${(realtime.cpuMhz / 1000).toFixed(2)} GHz`
      : t('monitor.cpuUnknown')
  );

  const chartOption = computed(() => {
    const axisLineColor = isDark.value ? '#4e5969' : '#e5e6eb';
    const splitLineColor = isDark.value ? '#3d3d3f' : '#e5e6eb';
    const labels = history.value.map((m) =>
      m.collectedAt ? m.collectedAt.slice(5, 16) : ''
    );
    return {
      tooltip: {
        trigger: 'axis',
        valueFormatter: (val: unknown) =>
          val == null ? '-' : `${Number(Number(val).toFixed(1))}%`,
      },
      legend: {
        data: [
          t('monitor.cpu'),
          t('monitor.mem'),
          t('monitor.disk'),
          t('monitor.load'),
        ],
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
        data: labels,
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
          data: history.value.map((m) => m.cpuPercent ?? null),
          itemStyle: { color: '#165dff' },
        },
        {
          name: t('monitor.mem'),
          type: 'line',
          smooth: true,
          showSymbol: false,
          data: history.value.map((m) => m.memPercent ?? null),
          itemStyle: { color: '#00b42a' },
        },
        {
          name: t('monitor.disk'),
          type: 'line',
          smooth: true,
          showSymbol: false,
          data: history.value.map((m) => m.diskPercent ?? null),
          itemStyle: { color: '#ff7d00' },
        },
        {
          // 负载曲线：以负载÷核数的饱和度百分比展示，与 CPU 使用率同轴对比
          name: t('monitor.load'),
          type: 'line',
          smooth: true,
          showSymbol: false,
          lineStyle: { type: 'dashed' },
          data: history.value.map(loadSaturation),
          itemStyle: { color: '#722ed1' },
        },
      ],
    };
  });

  const loadRealtime = async () => {
    if (!props.serverId) {
      return;
    }
    refreshing.value = true;
    try {
      const res = await fetchRealtimeMetric(props.serverId);
      if (res.data) {
        Object.assign(realtime, res.data);
      }
    } catch {
      // 请求层已统一提示
    } finally {
      refreshing.value = false;
    }
  };

  const loadHistory = async () => {
    if (!props.serverId) {
      return;
    }
    historyLoading.value = true;
    try {
      const now = Date.now();
      const begin = now - rangeHours.value * 3600 * 1000;
      const res = await fetchMetricHistory({
        serverId: props.serverId,
        beginTime: begin,
        endTime: now,
        limit: 1000,
      });
      history.value = res.data || [];
    } catch {
      // 请求层已统一提示
    } finally {
      historyLoading.value = false;
    }
  };

  const refresh = async () => {
    await loadRealtime();
    await loadHistory();
  };

  const onClose = () => {
    emit('update:visible', false);
  };

  watch(
    () => props.visible,
    (val) => {
      if (val && props.serverId) {
        history.value = [];
        Object.assign(realtime, {
          serverId: props.serverId,
          success: false,
          message: null,
        });
        refresh();
      }
    }
  );
</script>

<style scoped lang="less">
  .server-monitor {
    .toolbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-bottom: 16px;

      .collect-time {
        color: var(--color-text-3);
        font-size: 12px;
      }
    }

    .gauges {
      display: flex;
      flex-wrap: wrap;
      gap: 12px;
      justify-content: space-around;
      margin-bottom: 20px;

      .gauge {
        text-align: center;

        .load-value {
          color: var(--color-text-1);
          font-weight: 600;
          font-size: 26px;
        }

        .gauge-label {
          margin-top: 6px;
          color: var(--color-text-2);
          font-size: 13px;

          .gauge-sub {
            display: block;
            color: var(--color-text-3);
            font-size: 12px;
          }
        }
      }
    }

    .history {
      .history-title {
        display: flex;
        gap: 4px;
        align-items: center;
        margin-bottom: 8px;
        color: var(--color-text-1);
        font-weight: 500;

        .history-hint {
          color: var(--color-text-3);
          cursor: help;
        }
      }

      .chart-container {
        height: 300px;
      }
    }
  }
</style>
