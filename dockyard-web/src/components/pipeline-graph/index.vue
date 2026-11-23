<template>
  <div class="pipeline-graph">
    <div class="pg-scroll">
      <template v-for="(s, i) in steps" :key="s.stepNo">
        <a-tooltip :content="tipText(s)" position="top">
          <div
            class="pg-node"
            :class="[`pg-${s.status}`, { 'pg-current': s.stepNo === current }]"
            @click="emit('select', s.stepNo)"
          >
            <div class="pg-dot">
              <icon-check-circle-fill v-if="s.status === 'success'" />
              <icon-close-circle-fill v-else-if="s.status === 'failed'" />
              <icon-loading v-else-if="s.status === 'running'" spin />
              <icon-minus-circle-fill v-else-if="s.status === 'skipped'" />
              <icon-clock-circle v-else />
            </div>
            <div class="pg-name" :title="s.name">{{ s.stepNo }}. {{ s.name }}</div>
            <div class="pg-cost" :class="{ 'pg-cost-error': s.status === 'failed' }">
              {{ costText(s) }}
            </div>
            <button
              v-if="s.status === 'failed' && retryable"
              class="pg-retry"
              type="button"
              @click.stop="emit('retry', s.stepNo)"
            >
              {{ t('deployList.retryFromStep') }}
            </button>
          </div>
        </a-tooltip>
        <div
          v-if="i < steps.length - 1"
          class="pg-conn"
          :class="{ 'pg-conn-done': s.status === 'success' || s.status === 'skipped' }"
        ></div>
      </template>
    </div>
    <div class="pg-hint">{{ t('deployList.pipelineHint') }}</div>
  </div>
</template>

<script setup lang="ts">
  /**
   * 流水线可视化：横向节点流展示部署步骤的执行状态与耗时。
   * 节点颜色随状态变化，进行中节点脉冲高亮，点击节点跳转到对应日志。
   * 数据源与步骤条一致（TaskStep[]），SSE step 事件更新后自动重绘。
   */
  import { useI18n } from 'vue-i18n';
  import dayjs from 'dayjs';
  import type { TaskStep } from '@/api/deploy';

  defineProps<{
    steps: TaskStep[];
    current?: number;
    /** 任务失败时为 true：failed 节点下方展示“从此步重试”入口（断点续跑） */
    retryable?: boolean;
  }>();

  const emit = defineEmits<{ (e: 'select', stepNo: number): void; (e: 'retry', stepNo: number): void }>();

  const { t } = useI18n();

  /** 单步耗时文案：完成/失败显示耗时，运行中/跳过显示状态词 */
  const costText = (s: TaskStep): string => {
    if (s.status === 'skipped') {return t('deployList.stepSkipped');}
    if (s.status === 'running') {return t('deployList.stepRunning');}
    if (!s.startTime || !s.endTime) {return '';}
    const diffMs = Math.max(0, dayjs(s.endTime).diff(dayjs(s.startTime)));
    if (diffMs < 1000) {return `${diffMs}ms`;}
    if (diffMs < 60000) {return `${(diffMs / 1000).toFixed(1)}s`;}
    return `${Math.floor(diffMs / 60000)}m${Math.round((diffMs % 60000) / 1000)}s`;
  };

  /** 悬浮提示：步骤名 + 错误信息（失败时） */
  const tipText = (s: TaskStep): string => {
    const cost = costText(s);
    const base = `${s.stepNo}. ${s.name}${cost ? ` · ${cost}` : ''}`;
    return s.status === 'failed' && s.errorMsg ? `${base}\n${s.errorMsg}` : base;
  };
</script>

<style scoped lang="less">
  .pipeline-graph {
    margin-bottom: 12px;
    padding: 14px 12px 10px;
    border: 1px solid var(--color-border-2);
    border-radius: 4px;
    background: var(--color-fill-1);
  }

  .pg-scroll {
    display: flex;
    align-items: flex-start;
    overflow-x: auto;
    padding-bottom: 6px;
  }

  .pg-node {
    flex-shrink: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    width: 96px;
    cursor: pointer;

    .pg-dot {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 28px;
      height: 28px;
      font-size: 18px;
      border-radius: 50%;
      background: var(--color-bg-2);
      border: 2px solid var(--color-border-3);
      color: var(--color-text-3);
      transition: transform 0.15s ease;
    }

    &:hover .pg-dot {
      transform: scale(1.1);
    }

    .pg-name {
      margin-top: 6px;
      max-width: 96px;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: 12px;
      color: var(--color-text-2);
      text-align: center;
    }

    .pg-cost {
      margin-top: 2px;
      font-size: 11px;
      color: var(--color-text-4);
      font-variant-numeric: tabular-nums;
    }

    .pg-cost-error {
      color: rgb(var(--red-6));
    }
  }

  .pg-success .pg-dot {
    border-color: rgb(var(--green-6));
    color: rgb(var(--green-6));
  }

  .pg-failed .pg-dot {
    border-color: rgb(var(--red-6));
    color: rgb(var(--red-6));
  }

  .pg-running .pg-dot {
    border-color: rgb(var(--arcoblue-6));
    color: rgb(var(--arcoblue-6));
    animation: pg-pulse 1.2s ease-in-out infinite;
  }

  .pg-skipped .pg-dot {
    border-color: var(--color-border-3);
    color: var(--color-text-4);
  }

  .pg-retry {
    margin-top: 3px;
    padding: 0;
    border: none;
    background: none;
    font-size: 11px;
    line-height: 1.4;
    color: rgb(var(--red-6));
    cursor: pointer;

    &:hover {
      text-decoration: underline;
    }
  }

  .pg-current .pg-name {
    color: rgb(var(--arcoblue-6));
    font-weight: 500;
  }

  .pg-conn {
    flex-shrink: 0;
    align-self: center;
    width: 32px;
    height: 2px;
    margin-top: -22px;
    background: var(--color-border-3);
  }

  .pg-conn-done {
    background: rgb(var(--green-6));
  }

  .pg-hint {
    margin-top: 6px;
    font-size: 11px;
    color: var(--color-text-4);
  }

  @keyframes pg-pulse {
    0%,
    100% {
      box-shadow: 0 0 0 0 rgba(var(--arcoblue-6), 0.4);
    }
    50% {
      box-shadow: 0 0 0 5px rgba(var(--arcoblue-6), 0);
    }
  }
</style>
