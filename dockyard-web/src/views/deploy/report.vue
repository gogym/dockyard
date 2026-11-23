<template>
  <div class="container">
    <a-card :bordered="false" class="general-card">
      <template #title>
        <div class="page-header">
          <span class="page-title">{{ t('deployList.reportTitle') }}</span>
        </div>
      </template>
      <template #extra>
        <a-space wrap>
          <a-select
            v-model="queryDays"
            class="filter-select"
            @change="loadReport"
          >
            <a-option :value="7">{{ t('deployList.reportDays7') }}</a-option>
            <a-option :value="30">{{ t('deployList.reportDays30') }}</a-option>
            <a-option :value="90">{{ t('deployList.reportDays90') }}</a-option>
          </a-select>
          <a-select
            v-model="queryServiceId"
            class="filter-select"
            allow-clear
            :placeholder="t('deployList.reportAllServices')"
            @change="loadReport"
          >
            <a-option v-for="svc in services" :key="svc.id" :value="svc.id">
              {{ svc.displayName || svc.name }}
            </a-option>
          </a-select>
          <a-select
            v-model="queryEnvId"
            class="filter-select"
            allow-clear
            :placeholder="t('deployList.reportAllEnvs')"
            @change="loadReport"
          >
            <a-option v-for="env in envs" :key="env.id" :value="env.id">{{
              env.name
            }}</a-option>
          </a-select>
        </a-space>
      </template>
      <div class="page-desc">{{ t('deployList.reportDesc') }}</div>

      <a-spin :loading="loading" style="width: 100%">
        <!-- 概览指标卡（可点击下钻到部署明细） -->
        <div class="stat-grid">
          <div
            class="stat-card stat-link"
            :title="t('deployList.reportDrillHint')"
            @click="drillAll"
          >
            <div class="stat-value">{{ report?.totalDeploy ?? 0 }}</div>
            <div class="stat-label">{{ t('deployList.reportStatTotal') }}</div>
          </div>
          <div class="stat-card">
            <div class="stat-value" :class="rateClass(successRate)"
              >{{ successRate }}%</div
            >
            <div class="stat-label">{{
              t('deployList.reportStatSuccessRate')
            }}</div>
          </div>
          <div class="stat-card">
            <div class="stat-value">{{
              formatCost(report?.avgCostMs || 0)
            }}</div>
            <div class="stat-label">{{
              t('deployList.reportStatAvgCost')
            }}</div>
          </div>
          <div
            class="stat-card stat-link"
            :title="t('deployList.reportDrillHint')"
            @click="drillFailed"
          >
            <div class="stat-value">{{ mttrText }}</div>
            <div class="stat-label">{{ t('deployList.reportStatMttr') }}</div>
          </div>
          <div class="stat-card">
            <div class="stat-value">{{ report?.rollbackCount ?? 0 }}</div>
            <div class="stat-label">{{
              t('deployList.reportStatRollback')
            }}</div>
          </div>
        </div>

        <!-- 图表：部署频率 + 结果分布 -->
        <a-row :gutter="16" class="chart-row">
          <a-col :xs="24" :md="15">
            <div class="chart-card">
              <div class="chart-title">{{
                t('deployList.reportChartFreq')
              }}</div>
              <EmptyState
                v-if="!hasDailyData"
                size="small"
                :title="t('deployList.approvalEmpty')"
                :description="t('deployList.approvalEmptyDesc')"
              />
              <Chart
                v-else
                class="chart-box"
                :option="freqChartOption"
                :auto-resize="true"
              />
            </div>
          </a-col>
          <a-col :xs="24" :md="9">
            <div class="chart-card">
              <div class="chart-title">{{
                t('deployList.reportChartRing')
              }}</div>
              <EmptyState
                v-if="!hasResultData"
                size="small"
                :title="t('deployList.approvalEmpty')"
                :description="t('deployList.approvalEmptyDesc')"
              />
              <Chart
                v-else
                class="chart-box"
                :option="ringChartOption"
                :auto-resize="true"
              />
            </div>
          </a-col>
        </a-row>

        <!-- 按服务统计 -->
        <div class="chart-card">
          <div class="chart-title">{{
            t('deployList.reportServiceTitle')
          }}</div>
          <a-table
            :data="report?.byService || []"
            :pagination="false"
            :bordered="{ cell: true }"
            size="small"
            :scroll="{ x: 640 }"
            @row-click="(record: any) => drillService(record.serviceName)"
          >
            <template #columns>
              <a-table-column
                :title="t('deployList.colService')"
                data-index="serviceName"
                :width="180"
                ellipsis
                tooltip
              />
              <a-table-column
                :title="t('deployList.reportColTotal')"
                data-index="total"
                :width="90"
                align="center"
              />
              <a-table-column
                :title="t('deployList.reportColSuccess')"
                data-index="success"
                :width="90"
                align="center"
              />
              <a-table-column
                :title="t('deployList.reportColFailed')"
                data-index="failed"
                :width="90"
                align="center"
              />
              <a-table-column
                :title="t('deployList.reportColSuccessRate')"
                :width="110"
                align="center"
              >
                <template #cell="{ record }">
                  <span :class="rateClass(record.successRate)"
                    >{{ record.successRate }}%</span
                  >
                </template>
              </a-table-column>
              <a-table-column
                :title="t('deployList.reportColAvgCost')"
                :width="110"
                align="center"
              >
                <template #cell="{ record }">{{
                  formatCost(record.avgCostMs)
                }}</template>
              </a-table-column>
            </template>
            <template #empty>
              <EmptyState
                size="small"
                :title="t('deployList.approvalEmpty')"
                :description="t('deployList.approvalEmptyDesc')"
              />
            </template>
          </a-table>
        </div>
      </a-spin>
    </a-card>
  </div>
</template>

<script lang="ts" setup>
  import { computed, onMounted, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { useRouter } from 'vue-router';
  import { Chart } from '@/components';
  import EmptyState from '@/components/empty-state/index.vue';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import { formatCost, rateClass } from '@/utils';
  import { listEnvs, type EnvInfo } from '@/api/env';
  import { fetchDoraReport, type DoraReport } from '@/api/report';
  import type { Id } from '@/api/id';
  import useThemes from '@/hooks/themes';

  const { t } = useI18n();
  const { isDark } = useThemes();
  const router = useRouter();

  const loading = ref(false);
  const report = ref<DoraReport | null>(null);
  const queryDays = ref(30);
  const queryServiceId = ref<Id | undefined>(undefined);
  const queryEnvId = ref<Id | undefined>(undefined);
  const services = ref<ServiceItem[]>([]);
  const envs = ref<EnvInfo[]>([]);

  const successRate = computed(() =>
    report.value ? Math.round((report.value.successRate || 0) * 10) / 10 : 0
  );

  const mttrText = computed(() => {
    const minutes = report.value?.mttrMinutes;
    if (minutes == null) {
      return t('deployList.reportMttrNA');
    }
    if (minutes < 60) {
      return `${Math.round(minutes)}m`;
    }
    return `${Math.floor(minutes / 60)}h${Math.round(minutes % 60)}m`;
  });

  /** 下钻到部署明细：复用列表页 query 初始化（时间窗口 + 服务名/环境/状态） */
  const drillQuery = (): Record<string, string> => {
    const end = Date.now();
    const begin = end - queryDays.value * 86400000;
    const q: Record<string, string> = {
      beginTime: String(begin),
      endTime: String(end),
    };
    if (queryServiceId.value !== undefined && queryServiceId.value !== null) {
      const svc = services.value.find(
        (item) => String(item.id) === String(queryServiceId.value)
      );
      if (svc) {
        q.serviceName = svc.name;
      }
    }
    // 环境条件也要带过去：否则下钻明细的统计范围比报表宽，数字对不上
    if (queryEnvId.value !== undefined && queryEnvId.value !== null) {
      q.envId = String(queryEnvId.value);
    }
    return q;
  };
  const drillAll = () =>
    router.push({ path: '/deploy/list', query: drillQuery() });
  const drillFailed = () =>
    router.push({
      path: '/deploy/list',
      query: { ...drillQuery(), status: 'failed' },
    });
  const drillService = (name: string) =>
    router.push({
      path: '/deploy/list',
      query: { ...drillQuery(), serviceName: name },
    });

  const loadReport = async () => {
    loading.value = true;
    try {
      const { data } = await fetchDoraReport({
        days: queryDays.value,
        serviceId: queryServiceId.value,
        envId: queryEnvId.value,
      });
      report.value = data || null;
    } catch {
      // 请求层已统一提示
      report.value = null;
    } finally {
      loading.value = false;
    }
  };

  const loadOptions = async () => {
    try {
      const [svcRes, envRes] = await Promise.all([
        listEnabledServices(),
        listEnvs(),
      ]);
      services.value = svcRes.data || [];
      envs.value = envRes.data || [];
    } catch {
      // 请求层已统一提示
    }
  };

  const hasDailyData = computed(() =>
    (report.value?.daily || []).some((item) => item.total > 0)
  );
  const hasResultData = computed(
    () =>
      (report.value?.successCount || 0) +
        (report.value?.failedCount || 0) +
        (report.value?.canceledCount || 0) >
      0
  );

  /** 部署频率：按日成功/失败堆叠柱状图（配色与工作台趋势一致） */
  const freqChartOption = computed(() => {
    const axisLineColor = isDark.value ? '#4e5969' : '#e5e6eb';
    const splitLineColor = isDark.value ? '#3d3d3f' : '#e5e6eb';
    const daily = report.value?.daily || [];
    return {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: {
        data: [t('deployList.statusSuccess'), t('deployList.statusFailed')],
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
        data: daily.map((item) => item.date.slice(5)),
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
          name: t('deployList.statusSuccess'),
          type: 'bar',
          stack: 'total',
          data: daily.map((item) => item.success),
          barMaxWidth: 20,
          itemStyle: { color: '#00b42a', borderRadius: [2, 2, 0, 0] },
        },
        {
          name: t('deployList.statusFailed'),
          type: 'bar',
          stack: 'total',
          data: daily.map((item) => item.failed),
          barMaxWidth: 20,
          itemStyle: { color: '#f53f3f', borderRadius: [2, 2, 0, 0] },
        },
      ],
    };
  });

  /** 结果分布环形图：成功/失败/取消 */
  const ringChartOption = computed(() => {
    return {
      tooltip: { trigger: 'item' },
      legend: { bottom: 0, textStyle: { color: '#86909c' } },
      series: [
        {
          type: 'pie',
          radius: ['45%', '70%'],
          center: ['50%', '45%'],
          avoidLabelOverlap: true,
          label: { show: false },
          data: [
            {
              name: t('deployList.statusSuccess'),
              value: report.value?.successCount || 0,
              itemStyle: { color: '#00b42a' },
            },
            {
              name: t('deployList.statusFailed'),
              value: report.value?.failedCount || 0,
              itemStyle: { color: '#f53f3f' },
            },
            {
              name: t('deployList.statusCanceled'),
              value: report.value?.canceledCount || 0,
              itemStyle: { color: '#86909c' },
            },
          ],
        },
      ],
    };
  });

  onMounted(() => {
    loadOptions();
    loadReport();
  });
</script>

<style scoped lang="less">
  .page-header {
    display: flex;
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

  .filter-select {
    width: 130px;
    max-width: 100%;
  }

  .stat-grid {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
    gap: 12px;
    margin-bottom: 16px;
  }

  .stat-card {
    padding: 14px 16px;
    text-align: center;
    background-color: var(--color-bg-2);
    border: 1px solid var(--color-border-2);
    border-radius: 6px;

    .stat-value {
      font-weight: 600;
      font-size: 22px;
      font-variant-numeric: tabular-nums;
    }

    .stat-label {
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  // 可下钻卡片：hover 提示可点击
  .stat-link {
    cursor: pointer;
    transition: border-color 0.2s;

    &:hover {
      border-color: rgb(var(--arcoblue-6));
    }
  }

  .rate-good {
    color: rgb(var(--green-6));
  }

  .rate-warn {
    color: rgb(var(--orange-6));
  }

  .rate-bad {
    color: rgb(var(--red-6));
  }

  .chart-row {
    margin-bottom: 16px;
  }

  .chart-card {
    padding: 14px 16px;
    background-color: var(--color-bg-2);
    border: 1px solid var(--color-border-2);
    border-radius: 6px;

    .chart-title {
      margin-bottom: 8px;
      font-weight: 500;
    }

    .chart-box {
      width: 100%;
      height: 300px;
    }
  }
</style>
