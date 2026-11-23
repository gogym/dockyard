<template>
  <div class="service-cards">
    <a-spin :loading="listLoading || loading" style="width: 100%">
      <div v-if="items.length" class="card-grid">
        <div
          v-for="item in items"
          :key="item.id"
          class="service-card"
          :class="{ disabled: item.status !== 1 }"
        >
          <div class="card-head">
            <div class="card-title">
              <span class="card-name">{{ item.displayName || item.name }}</span>
              <StatusTag kind="service" :value="item.serviceType" />
            </div>
            <StatusTag
              kind="enabled"
              :value="item.status"
              :label-on="t('serviceList.statusEnabled')"
              :label-off="t('serviceList.statusDisabled')"
            />
          </div>
          <div class="card-subname">{{ item.name }}</div>

          <div class="card-metrics">
            <div class="card-metric">
              <span
                class="metric-value"
                :class="rateClass(successRateOf(item.name))"
              >
                {{ hasStat(item.name) ? `${successRateOf(item.name)}%` : '-' }}
              </span>
              <span class="metric-label">{{
                t('serviceList.cardSuccessRate')
              }}</span>
            </div>
            <div class="card-metric">
              <span class="metric-value">{{
                statOf(item.name)?.total ?? 0
              }}</span>
              <span class="metric-label">{{
                t('serviceList.cardDeployCount')
              }}</span>
            </div>
            <div class="card-metric">
              <span class="metric-value">
                <StatusTag
                  v-if="lastStatusOf(item.name)"
                  kind="task"
                  :value="lastStatusOf(item.name)"
                />
                <span v-else>-</span>
              </span>
              <span class="metric-label">{{
                t('serviceList.cardLastResult')
              }}</span>
            </div>
          </div>

          <div class="card-tags">
            <a-tag
              v-if="item.webhookEnabled === 1"
              size="small"
              color="orangered"
              >Webhook</a-tag
            >
            <a-tag v-if="item.cronEnabled === 1" size="small" color="purple"
              >Cron</a-tag
            >
            <a-tag v-if="item.approvalRequired === 1" size="small" color="gold">
              {{ t('serviceList.cardApproval') }}
            </a-tag>
            <a-tag v-if="healthCheckUrlOf(item)" size="small" color="green">
              {{ t('serviceList.cardHealthCheck') }}
            </a-tag>
            <a-tag
              v-for="(step, i) in (item.pipelineSteps || []).slice(0, 3)"
              :key="i"
              size="small"
              color="arcoblue"
            >
              {{ step.name }}
            </a-tag>
            <a-tag
              v-if="(item.pipelineSteps || []).length > 3"
              size="small"
              color="gray"
            >
              +{{ item.pipelineSteps!.length - 3 }}
            </a-tag>
            <span v-if="!cardHasTags(item)" class="card-tags-empty">-</span>
          </div>

          <div class="card-foot">
            <span class="card-last-time">{{
              statOf(item.name)?.last?.createdAt || '-'
            }}</span>
            <a-space size="mini">
              <a-button size="mini" type="text" @click="emit('detail', item)">{{
                t('serviceList.detail')
              }}</a-button>
              <a-button
                v-if="has(['service:edit'])"
                size="mini"
                type="text"
                @click="emit('edit', item)"
              >
                {{ t('serviceList.edit') }}
              </a-button>
              <a-button
                v-if="has(['service:delete'])"
                size="mini"
                type="text"
                status="danger"
                @click="emit('remove', item)"
              >
                {{ t('serviceList.delete') }}
              </a-button>
            </a-space>
          </div>
        </div>
      </div>
      <EmptyState
        v-else
        :title="t('serviceList.emptyTitle')"
        :description="t('serviceList.emptyDesc')"
      >
        <a-button
          v-if="has(['service:edit'])"
          type="primary"
          size="small"
          @click="emit('create')"
        >
          {{ t('serviceList.create') }}
        </a-button>
      </EmptyState>
    </a-spin>
    <div class="card-pagination">
      <a-pagination
        :total="total"
        :current="current"
        :page-size="pageSize"
        show-total
        @change="(page: number) => emit('page-change', page)"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
  import { onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import usePermission from '@/hooks/permission';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import type { ServiceItem } from '@/api/service';
  import useServiceStats, { rateClass } from '../composables/use-service-stats';
  import { healthCheckUrlOf } from '../step-meta';

  defineProps<{
    items: ServiceItem[];
    /** 列表请求进行中：分页/搜索时卡片区同样转圈，避免翻页无反馈 */
    listLoading: boolean;
    total: number;
    current: number;
    pageSize: number;
  }>();

  const emit = defineEmits<{
    (e: 'detail', item: ServiceItem): void;
    (e: 'edit', item: ServiceItem): void;
    (e: 'remove', item: ServiceItem): void;
    (e: 'create'): void;
    (e: 'page-change', page: number): void;
  }>();

  const { t } = useI18n();
  const { has } = usePermission();

  // 近期任务统计随卡片视图挂载拉取一次（与服务详情抽屉共用实现）
  const { loading, load, statOf, hasStat, successRateOf, lastStatusOf } =
    useServiceStats();
  onMounted(load);

  const cardHasTags = (item: ServiceItem): boolean =>
    item.webhookEnabled === 1 ||
    item.cronEnabled === 1 ||
    item.approvalRequired === 1 ||
    (item.pipelineSteps || []).length > 0;
</script>

<style scoped lang="less">
  .service-cards {
    .card-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
      gap: 16px;
    }

    .service-card {
      display: flex;
      flex-direction: column;
      gap: 10px;
      padding: 14px 16px;
      background-color: var(--color-bg-2);
      border: 1px solid var(--color-border-2);
      border-radius: 6px;
      transition: box-shadow 0.2s, border-color 0.2s;

      &:hover {
        border-color: rgb(var(--arcoblue-6));
        box-shadow: 0 2px 12px rgb(0 0 0 / 8%);
      }

      &.disabled {
        opacity: 0.6;
      }
    }

    .card-head {
      display: flex;
      gap: 8px;
      align-items: flex-start;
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
      font-weight: 600;
      font-size: 15px;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .card-subname {
      margin-top: -6px;
      color: var(--color-text-3);
      font-size: 12px;
    }

    .card-metrics {
      display: flex;
      gap: 8px;
      padding: 10px 0;
      border-top: 1px solid var(--color-border-1);
      border-bottom: 1px solid var(--color-border-1);
    }

    .card-metric {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: 4px;
      align-items: center;
    }

    .metric-value {
      font-weight: 600;
      font-size: 16px;
      font-variant-numeric: tabular-nums;

      &.rate-good {
        color: rgb(var(--green-6));
      }

      &.rate-warn {
        color: rgb(var(--orange-6));
      }

      &.rate-bad {
        color: rgb(var(--red-6));
      }
    }

    .metric-label {
      color: var(--color-text-3);
      font-size: 12px;
    }

    .card-tags {
      display: flex;
      flex-wrap: wrap;
      gap: 4px;
      min-height: 24px;
    }

    .card-tags-empty {
      color: var(--color-text-4);
    }

    .card-foot {
      display: flex;
      gap: 8px;
      align-items: center;
      justify-content: space-between;
    }

    .card-last-time {
      color: var(--color-text-3);
      font-size: 12px;
    }

    .card-pagination {
      display: flex;
      justify-content: flex-end;
      margin-top: 16px;
    }
  }
</style>
