<template>
  <div class="cron-editor">
    <div class="cron-mode-row">
      <a-radio-group v-model="mode" type="button" size="small" @change="onModeChange">
        <a-radio value="visual">{{ t('serviceList.cronModeVisual') }}</a-radio>
        <a-radio value="expr">{{ t('serviceList.cronModeExpr') }}</a-radio>
      </a-radio-group>
      <code v-if="mode === 'visual'" class="cron-expression">{{ expression || ' ' }}</code>
    </div>

    <div v-if="mode === 'visual'" class="cron-visual">
      <a-select v-model="kind" size="small" class="cron-kind">
        <a-option value="interval">{{ t('serviceList.cronKindInterval') }}</a-option>
        <a-option value="hourly">{{ t('serviceList.cronKindHourly') }}</a-option>
        <a-option value="daily">{{ t('serviceList.cronKindDaily') }}</a-option>
        <a-option value="weekly">{{ t('serviceList.cronKindWeekly') }}</a-option>
        <a-option value="monthly">{{ t('serviceList.cronKindMonthly') }}</a-option>
      </a-select>

      <!-- 固定间隔：每 N 分钟执行 -->
      <template v-if="kind === 'interval'">
        <span class="cron-inline-label">{{ t('serviceList.cronEvery') }}</span>
        <a-input-number v-model="intervalMinutes" size="small" :min="1" :max="59" class="cron-num" />
        <span class="cron-inline-label">{{ t('serviceList.cronMinutes') }}</span>
      </template>

      <!-- 每小时：第 m 分执行 -->
      <template v-else-if="kind === 'hourly'">
        <span class="cron-inline-label">{{ t('serviceList.cronAtMinute') }}</span>
        <a-input-number v-model="hourlyMinute" size="small" :min="0" :max="59" class="cron-num" />
        <span class="cron-inline-label">{{ t('serviceList.cronMinuteUnit') }}</span>
      </template>

      <!-- 每天 / 每周 / 每月：指定时间点 -->
      <template v-else>
        <template v-if="kind === 'weekly'">
          <span class="cron-inline-label">{{ t('serviceList.cronEvery') }}</span>
          <a-select v-model="weekDay" size="small" class="cron-week">
            <a-option v-for="d in WEEK_OPTIONS" :key="d.value" :value="d.value">
              {{ d.label }}
            </a-option>
          </a-select>
        </template>
        <template v-if="kind === 'monthly'">
          <span class="cron-inline-label">{{ t('serviceList.cronMonthlyAt') }}</span>
          <a-input-number v-model="monthDay" size="small" :min="1" :max="28" class="cron-num" />
          <span class="cron-inline-label">{{ t('serviceList.cronDayUnit') }}</span>
        </template>
        <span class="cron-inline-label">{{ t('serviceList.cronAtTime') }}</span>
        <a-input-number v-model="timeHour" size="small" :min="0" :max="23" class="cron-num" />
        <span class="cron-unit">{{ t('serviceList.cronHour') }}</span>
        <a-input-number v-model="timeMinute" size="small" :min="0" :max="59" class="cron-num" />
        <span class="cron-unit">{{ t('serviceList.cronMinute') }}</span>
        <a-input-number v-model="timeSecond" size="small" :min="0" :max="59" class="cron-num" />
        <span class="cron-unit">{{ t('serviceList.cronSecond') }}</span>
      </template>
    </div>
    <a-input v-else v-model="exprText" :max-length="64" placeholder="0 0 2 * * ?" allow-clear />

    <div class="cron-preview">
      <template v-if="previewTimes.length">
        <div class="cron-preview-title">{{ t('serviceList.cronPreviewTitle') }}</div>
        <div v-for="(item, i) in previewTimes" :key="i" class="cron-preview-item">
          {{ item }}
        </div>
      </template>
      <span v-else-if="expression && !isValid" class="cron-preview-invalid">
        {{ t('serviceList.cronInvalid') }}
      </span>
      <span v-else-if="expression && previewUnsupported" class="cron-preview-invalid">
        {{ t('serviceList.cronPreviewUnsupported') }}
      </span>
    </div>
  </div>
</template>

<script setup lang="ts">
  import { computed, ref, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import dayjs from 'dayjs';
  import { cronNext, hasCronSpecialSyntax, isValidCron } from '@/utils/cron';

  const props = defineProps<{ modelValue: string }>();
  const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>();

  const { t } = useI18n();

  const mode = ref<'visual' | 'expr'>('visual');
  const kind = ref<'interval' | 'hourly' | 'daily' | 'weekly' | 'monthly'>('daily');
  const intervalMinutes = ref(5);
  const hourlyMinute = ref(0);
  const weekDay = ref(1); // Spring 语义：1 = 周一
  const monthDay = ref(1);
  const timeHour = ref(2);
  const timeMinute = ref(0);
  const timeSecond = ref(0);
  const exprText = ref('');

  // 周选项（Spring 语义：0 = 周日，1-6 = 周一至周六）
  const WEEK_OPTIONS = [1, 2, 3, 4, 5, 6, 0].map((value) => ({
    value,
    label: t(`serviceList.cronWeek_${value}`),
  }));

  const pad = (n: number) => String(n).padStart(2, '0');

  /** 当前配置对应的表达式（可视化模式实时拼装，表达式模式取原值） */
  const expression = computed(() => {
    if (mode.value === 'expr') {return exprText.value;}
    const time = `${pad(timeSecond.value)} ${pad(timeMinute.value)} ${pad(timeHour.value)}`;
    switch (kind.value) {
      case 'interval':
        return `0 0/${Math.max(1, intervalMinutes.value)} * * * ?`;
      case 'hourly':
        return `0 ${hourlyMinute.value} * * * ?`;
      case 'daily':
        return `${time} * * ?`;
      case 'weekly':
        return `${time} ? * ${weekDay.value}`;
      case 'monthly':
        return `${time} ${monthDay.value} * ?`;
      default:
        return '';
    }
  });

  const isValid = computed(() => isValidCron(expression.value));
  const previewUnsupported = computed(() => hasCronSpecialSyntax(expression.value));
  const previewTimes = computed(() =>
    isValid.value && !previewUnsupported.value
      ? cronNext(expression.value, 5).map((d) => dayjs(d).format('YYYY-MM-DD HH:mm:ss'))
      : []
  );

  /** 尝试把已有表达式解析回可视化状态；无法识别返回 false */
  const parseToVisual = (expr: string): boolean => {
    const f = expr.trim().split(/\s+/);
    if (f.length !== 6) {return false;}
    const [sec, min, hr, dom, mon, dow] = f;
    const fixedNum = (x: string, lo: number, hi: number) =>
      /^\d+$/.test(x) && Number(x) >= lo && Number(x) <= hi;
    const fixedTime =
      fixedNum(sec, 0, 59) && fixedNum(min, 0, 59) && fixedNum(hr, 0, 23);
    if (fixedTime && dom === '*' && mon === '*' && dow === '?') {
      kind.value = 'daily';
      timeSecond.value = Number(sec);
      timeMinute.value = Number(min);
      timeHour.value = Number(hr);
      return true;
    }
    if (fixedTime && dom === '?' && mon === '*' && /^\d$/.test(dow)) {
      kind.value = 'weekly';
      weekDay.value = Number(dow);
      timeSecond.value = Number(sec);
      timeMinute.value = Number(min);
      timeHour.value = Number(hr);
      return true;
    }
    if (fixedTime && fixedNum(dom, 1, 31) && mon === '*' && dow === '?') {
      kind.value = 'monthly';
      monthDay.value = Number(dom);
      timeSecond.value = Number(sec);
      timeMinute.value = Number(min);
      timeHour.value = Number(hr);
      return true;
    }
    if (sec === '0' && fixedNum(min, 0, 59) && hr === '*' && dom === '*' && mon === '*' && dow === '?') {
      kind.value = 'hourly';
      hourlyMinute.value = Number(min);
      return true;
    }
    const intervalMatch = min.match(/^(?:0|\*)\/([1-9]\d*)$/);
    if (
      sec === '0' &&
      intervalMatch &&
      Number(intervalMatch[1]) <= 59 &&
      hr === '*' &&
      dom === '*' &&
      mon === '*' &&
      dow === '?'
    ) {
      kind.value = 'interval';
      intervalMinutes.value = Number(intervalMatch[1]);
      return true;
    }
    return false;
  };

  const applyIncoming = (value: string) => {
    exprText.value = value;
    if (parseToVisual(value)) {
      mode.value = 'visual';
    } else {
      mode.value = 'expr';
    }
  };

  /** 模式切换：表达式 → 可视化时尝试解析，失败则留在表达式模式 */
  const onModeChange = (value: string | number | boolean) => {
    if (value === 'visual' && !parseToVisual(props.modelValue)) {
      mode.value = 'expr';
    }
  };

  watch(
    () => props.modelValue,
    (value) => {
      if (value === expression.value) {return;}
      applyIncoming(value ?? '');
    },
    { immediate: true }
  );

  // 任一内部状态变化即同步表达式到父组件
  watch(
    [
      mode,
      kind,
      intervalMinutes,
      hourlyMinute,
      weekDay,
      monthDay,
      timeHour,
      timeMinute,
      timeSecond,
      exprText,
    ],
    () => {
      const next = expression.value;
      if (next !== props.modelValue) {emit('update:modelValue', next);}
    }
  );
</script>

<style scoped lang="less">
  .cron-editor {
    width: 100%;

    .cron-mode-row {
      display: flex;
      align-items: center;
      gap: 12px;
      margin-bottom: 8px;

      .cron-expression {
        flex: 1;
        min-width: 0;
        padding: 2px 8px;
        overflow: hidden;
        font-family: 'JetBrains Mono', Consolas, monospace;
        font-size: 12px;
        color: var(--color-text-2);
        text-overflow: ellipsis;
        white-space: nowrap;
        background: var(--color-fill-2);
        border-radius: 4px;
      }
    }

    .cron-visual {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;

      .cron-kind {
        width: 120px;
      }

      .cron-week {
        width: 100px;
      }

      .cron-num {
        width: 84px;
      }

      .cron-inline-label,
      .cron-unit {
        font-size: 13px;
        color: var(--color-text-2);
      }
    }

    .cron-preview {
      margin-top: 8px;
      padding: 8px 10px;
      font-size: 12px;
      color: var(--color-text-3);
      background: var(--color-fill-1);
      border-radius: 4px;

      .cron-preview-title {
        margin-bottom: 4px;
        font-weight: 500;
        color: var(--color-text-2);
      }

      .cron-preview-item {
        font-family: 'JetBrains Mono', Consolas, monospace;
        line-height: 20px;
      }

      .cron-preview-invalid {
        color: rgb(var(--red-6));
      }
    }
  }
</style>
