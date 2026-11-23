<template>
  <a-drawer
    v-model:visible="visible"
    :title="`${t('deployList.logsTitle')} #${logTaskId} ${logServiceName}`"
    :width="720"
    :footer="false"
    unmount-on-close
    @close="logStream.disconnect()"
  >
    <!-- 状态标记与步骤总览同行：任务级信息归位，无步骤时也展示状态 -->
    <div v-if="logSteps.length || logTaskStatus" class="log-steps-summary">
      <a-space :size="8">
        <a-tag v-if="logTaskStatus === 'running'" color="blue">
          <icon-loading spin /> {{ t('deployList.statusRunning') }}
        </a-tag>
        <a-tag v-else-if="logTaskStatus === 'success'" color="green">{{
          t('deployList.statusSuccess')
        }}</a-tag>
        <a-tag v-else-if="logTaskStatus === 'failed'" color="red">{{
          t('deployList.statusFailed')
        }}</a-tag>
        <a-tag v-else-if="logTaskStatus === 'canceled'" color="gray">{{
          t('deployList.statusCanceled')
        }}</a-tag>
        <a-tag v-else color="orangered">{{
          t('deployList.statusPending')
        }}</a-tag>
        <span v-if="logSteps.length">{{
          t('deployList.stepSummary', {
            done: finishedStepCount,
            total: logSteps.length,
          })
        }}</span>
      </a-space>
      <a-radio-group
        v-if="logSteps.length"
        v-model="stepView"
        type="button"
        size="mini"
      >
        <a-radio value="graph">{{ t('deployList.stepViewGraph') }}</a-radio>
        <a-radio value="list">{{ t('deployList.stepViewList') }}</a-radio>
      </a-radio-group>
    </div>
    <PipelineGraph
      v-if="logSteps.length && stepView === 'graph'"
      :steps="logSteps"
      :current="currentStepNo"
      :retryable="logTaskStatus === 'failed' && has(['deploy:create'])"
      @select="onGraphSelect"
      @retry="emit('retry', logTaskId)"
    />
    <a-steps
      v-if="logSteps.length && stepView === 'list'"
      small
      changeable
      class="log-steps"
      :current="currentStepNo - 1"
      @change="onStepClick"
    >
      <a-step v-for="s in logSteps" :key="s.stepNo" :status="stepStatus(s)">
        <!-- Arco a-step 的标题走默认插槽（无 #title 具名插槽），必须直接写在组件内 -->
        <span :title="s.errorMsg || ''">
          {{ s.stepNo }}. {{ s.name }}
          <span
            v-if="stepCostText(s)"
            class="step-cost"
            :class="{ 'step-cost-error': s.status === 'failed' }"
          >
            {{ stepCostText(s) }}
          </span>
        </span>
      </a-step>
    </a-steps>
    <div v-if="stepBars.length" class="step-waterfall">
      <div class="swf-title">{{ t('deployList.stepTimelineTitle') }}</div>
      <div v-for="bar in stepBars" :key="`wf-${bar.stepNo}`" class="swf-row">
        <span class="swf-name" :title="bar.name"
          >{{ bar.stepNo }}. {{ bar.name }}</span
        >
        <div class="swf-track">
          <div
            class="swf-bar"
            :class="`swf-bar-${bar.status}`"
            :style="{
              marginLeft: `${bar.leftPercent}%`,
              width: `${bar.widthPercent}%`,
            }"
          ></div>
        </div>
        <span
          class="step-cost swf-cost"
          :class="{ 'step-cost-error': bar.status === 'failed' }"
          >{{ bar.costText }}</span
        >
      </div>
      <div v-if="stepAxisText" class="swf-axis">
        <span>{{ stepAxisText.start }}</span>
        <span>{{ stepAxisText.end }}</span>
      </div>
    </div>
    <div class="log-toolbar">
      <a-space class="log-toolbar-actions" wrap>
        <a-input-search
          v-model="logSearch.keyword"
          :placeholder="t('deployList.logSearchPlaceholder')"
          :style="{ width: '180px' }"
          size="mini"
          allow-clear
          @input="onSearchInput"
          @search="jumpToMatch(1)"
        />
        <template v-if="logMatches.length">
          <span class="log-match-count"
            >{{ logSearch.index + 1 }}/{{ logMatches.length }}</span
          >
          <a-button size="mini" type="text" @click="jumpToMatch(-1)">
            <template #icon><icon-up /></template>
          </a-button>
          <a-button size="mini" type="text" @click="jumpToMatch(1)">
            <template #icon><icon-down /></template>
          </a-button>
        </template>
        <a-select v-model="logLevel" size="mini" style="width: 96px">
          <a-option value="all">{{ t('deployList.logLevelAll') }}</a-option>
          <a-option value="info">{{ t('deployList.logLevelInfo') }}</a-option>
          <a-option value="warn">{{ t('deployList.logLevelWarn') }}</a-option>
          <a-option value="error">{{ t('deployList.logLevelError') }}</a-option>
        </a-select>
      </a-space>
    </div>
    <div class="log-toolbar-sub">
      <a-space :size="8">
        <a-button
          size="mini"
          type="text"
          class="log-icon-btn"
          :class="{ 'log-icon-btn-active': showTimestamp }"
          @click="showTimestamp = !showTimestamp"
        >
          <template #icon><icon-clock-circle /></template>
          {{ t('deployList.logTimestamp') }}
        </a-button>
        <a-button
          size="mini"
          type="text"
          class="log-icon-btn"
          :class="{ 'log-icon-btn-active': autoScroll }"
          @click="autoScroll = !autoScroll"
        >
          <template #icon><icon-arrow-down /></template>
          {{ t('deployList.autoScroll') }}
        </a-button>
        <span class="log-line-count">{{
          t('deployList.logLines', { count: displayLines.length })
        }}</span>
      </a-space>
      <a-space :size="8">
        <a-button
          size="mini"
          type="text"
          class="log-icon-btn"
          @click="scrollToBottom"
        >
          <template #icon><icon-to-bottom /></template>
          {{ t('deployList.scrollToBottom') }}
        </a-button>
        <a-button
          size="mini"
          type="text"
          class="log-icon-btn"
          @click="copyAllLogs"
        >
          <template #icon><icon-copy /></template>
          {{ t('deployList.logCopy') }}
        </a-button>
        <a-button
          size="mini"
          type="text"
          class="log-icon-btn"
          @click="downloadLogs"
        >
          <template #icon><icon-download /></template>
          {{ t('deployList.logDownload') }}
        </a-button>
      </a-space>
    </div>
    <div v-if="hiddenLineCount > 0" class="log-truncated">
      {{ t('deployList.logTruncated', { hidden: hiddenLineCount }) }}
      <a-button size="mini" type="text" @click="showAllLines = true">
        {{ t('deployList.logShowAll') }}
      </a-button>
    </div>
    <!-- 断线可见：SSE 断开自动重连中/重试超限时给出显式提示与手动重连入口 -->
    <LogStreamBanner
      v-if="logStreamLost"
      :status="logStreamStatus"
      :retry-count="logStreamRetryCount"
      @reconnect="logStream.reconnect()"
    />
    <div ref="logContainer" class="log-container" @scroll="onLogScroll">
      <template v-for="(line, i) in renderLogLines" :key="line.lineNo">
        <div
          v-if="stepHeaderFor(line, i + logStartIndex)"
          class="step-divider"
          :class="{ 'step-divider-failed': isFailedStepLine(line) }"
          :data-line-header="line.lineNo"
        >
          ▶ {{ stepHeaderFor(line, i + logStartIndex) }}
        </div>
        <div
          class="log-line"
          :data-line="line.lineNo"
          :class="{
            'step-line': line.stepNo > 0,
            'step-line-active':
              line.stepNo > 0 && line.stepNo === currentStepNo,
            'log-line-match': isMatchedLine(line),
            'log-line-error': isErrorLine(line),
          }"
        >
          <span class="log-line-no">{{ line.lineNo }}</span>
          <span v-if="showTimestamp" class="log-time">{{ line.logTime }}</span>
          <span class="log-content"
            ><span
              v-for="(seg, si) in segmentsOf(line)"
              :key="si"
              :style="segmentStyle(seg)"
              >{{ seg.text }}</span
            ></span
          >
        </div>
      </template>
      <a-empty
        v-if="logLines.length === 0"
        :description="t('deployList.logEmpty')"
        style="margin-top: 80px"
      />
    </div>
  </a-drawer>
</template>

<script setup lang="ts">
  /**
   * 任务实时日志抽屉：日志流（SSE / 历史回放）、级别过滤、ANSI 着色、步骤时间轴、搜索与渲染窗口。
   * 打开或切换任务（task prop 变化）时自行开流；任务终态通过 refresh 事件让父列表刷新行状态
   */
  import { ref, reactive, computed, nextTick, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import {
    openLogStream,
    fetchTaskLogs,
    getTaskSteps,
    isTaskFinished,
    type TaskItem,
    type TaskLogLine,
    type TaskStep,
  } from '@/api/deploy';
  import type { Id } from '@/api/id';
  import { formatCost } from '@/utils';
  import { copyToClipboard } from '@/utils/clipboard';
  import {
    parseAnsi,
    stripAnsi,
    segmentStyle,
    type AnsiSegment,
  } from '@/utils/ansi';
  import { useLogStream } from '@/hooks/use-log-stream';
  import usePermission from '@/hooks/permission';
  import PipelineGraph from '@/components/pipeline-graph/index.vue';
  import LogStreamBanner from '@/components/log-stream-banner/index.vue';

  const props = defineProps<{
    visible: boolean;
    task: TaskItem | null;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'refresh'): void;
    (e: 'retry', taskId: Id): void;
  }>();

  const { t } = useI18n();
  const { has } = usePermission();
  const logContainer = ref<HTMLElement>();

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  const logTaskId = ref<Id>(0);
  const logServiceName = ref('');
  const logTaskStatus = ref('');
  const logLines = ref<TaskLogLine[]>([]);
  const logSteps = ref<TaskStep[]>([]);
  const currentStepNo = ref(0);
  const stepView = ref<'graph' | 'list'>('graph');
  const autoScroll = ref(true);

  // ---------- 日志级别过滤 / ANSI 着色 / 时间戳 ----------
  const logLevel = ref<'all' | 'info' | 'warn' | 'error'>('all');
  const showTimestamp = ref(false);

  /** 各级别对应的严重度阈值（低于阈值的行被过滤） */
  const LEVEL_THRESHOLD: Record<'all' | 'info' | 'warn' | 'error', number> = {
    all: 0,
    info: 1,
    warn: 2,
    error: 3,
  };

  /** 行严重度：3 错误 / 2 警告 / 1 普通（整词匹配，避免路径中的 error 误判） */
  const levelOf = (line: TaskLogLine): number => {
    const c = line.content;
    if (/(^|\W)(error|exception|fatal|failed)(\W|$)/i.test(c)) {
      return 3;
    }
    if (/(^|\W)(warn|warning)(\W|$)/i.test(c)) {
      return 2;
    }
    return 1;
  };

  /** 按当前级别阈值过滤后的可见行（级别过滤与搜索/渲染窗口均基于此） */
  const displayLines = computed(() => {
    const threshold = LEVEL_THRESHOLD[logLevel.value];
    if (threshold <= 1) {
      return logLines.value;
    }
    return logLines.value.filter((line) => levelOf(line) >= threshold);
  });

  // ANSI 片段缓存：按行号缓存解析结果，避免流式刷新时重复解析已渲染行
  const segCache = new Map<number, AnsiSegment[]>();
  const segmentsOf = (line: TaskLogLine): AnsiSegment[] => {
    let segs = segCache.get(line.lineNo);
    if (!segs) {
      segs = parseAnsi(line.content);
      segCache.set(line.lineNo, segs);
    }
    return segs;
  };

  /** 步骤状态 → a-steps status 映射 */
  const stepStatus = (
    step: TaskStep
  ): 'finish' | 'process' | 'error' | 'wait' => {
    if (step.status === 'success') {
      return 'finish';
    }
    if (step.status === 'running') {
      return 'process';
    }
    if (step.status === 'failed') {
      return 'error';
    }
    return 'wait';
  };

  /** 已完成步骤数（成功 + 跳过） */
  const finishedStepCount = computed(
    () =>
      logSteps.value.filter(
        (s) => s.status === 'success' || s.status === 'skipped'
      ).length
  );

  /** 单步耗时文案：完成/失败显示耗时，运行中/跳过显示状态词 */
  const stepCostText = (step: TaskStep): string => {
    if (step.status === 'skipped') {
      return t('deployList.stepSkipped');
    }
    if (step.status === 'running') {
      return t('deployList.stepRunning');
    }
    if (!step.startTime || !step.endTime) {
      return '';
    }
    const diffMs = Math.max(0, dayjs(step.endTime).diff(dayjs(step.startTime)));
    return formatCost(diffMs);
  };

  /**
   * 步骤精确时间轴（甘特）：以最早步骤开始 → 最晚步骤结束为基准，
   * 每步条形按实际起止时间绝对定位，步骤间等待间隙真实可见；
   * 进行中步骤以当前时刻为右端点动态延伸
   */
  interface StepBar {
    stepNo: number;
    name: string;
    status: TaskStep['status'];
    costMs: number;
    costText: string;
    leftPercent: number;
    widthPercent: number;
  }
  const stepBars = computed<StepBar[]>(() => {
    const now = Date.now();
    let axisStart = Infinity;
    let axisEnd = 0;
    const parsed = logSteps.value
      .filter((s) => s.startTime && (s.endTime || s.status === 'running'))
      .map((s) => {
        const start = dayjs(s.startTime).valueOf();
        const end = s.endTime ? dayjs(s.endTime).valueOf() : now;
        axisStart = Math.min(axisStart, start);
        axisEnd = Math.max(axisEnd, end);
        return {
          stepNo: s.stepNo,
          name: s.name,
          status: s.status,
          start,
          costMs: Math.max(0, end - start),
          costText: stepCostText(s),
        };
      });
    const total = axisEnd - axisStart;
    if (!parsed.length || total <= 0) {
      return [];
    }
    return parsed.map((x) => ({
      stepNo: x.stepNo,
      name: x.name,
      status: x.status,
      costMs: x.costMs,
      costText: x.costText,
      leftPercent: ((x.start - axisStart) / total) * 100,
      widthPercent: Math.max((x.costMs / total) * 100, 1),
    }));
  });

  /** 时间轴两端刻度（与 stepBars 同基准） */
  const stepAxisText = computed(() => {
    let axisStart = Infinity;
    let axisEnd = 0;
    logSteps.value.forEach((s) => {
      if (!s.startTime || !(s.endTime || s.status === 'running')) {
        return;
      }
      axisStart = Math.min(axisStart, dayjs(s.startTime).valueOf());
      axisEnd = Math.max(
        axisEnd,
        s.endTime ? dayjs(s.endTime).valueOf() : Date.now()
      );
    });
    if (!Number.isFinite(axisStart) || axisEnd <= axisStart) {
      return null;
    }
    return {
      start: dayjs(axisStart).format('HH:mm:ss'),
      end: dayjs(axisEnd).format('HH:mm:ss'),
    };
  });

  /** 某行是否为步骤首行（渲染步骤分隔标题），返回标题文案 */
  const stepHeaderFor = (line: TaskLogLine, idx: number): string | null => {
    if (!line.stepNo) {
      return null;
    }
    const prev = idx > 0 ? displayLines.value[idx - 1] : null;
    if (prev && prev.stepNo === line.stepNo) {
      return null;
    }
    const step = logSteps.value.find((s) => s.stepNo === line.stepNo);
    if (!step) {
      return `${line.stepNo}. #${line.stepNo}`;
    }
    const title = `${line.stepNo}. ${step.name}`;
    return step.status === 'failed' && step.errorMsg
      ? `${title}（${step.errorMsg}）`
      : title;
  };

  const scrollToLine = (lineNo?: number) => {
    if (!lineNo || !logContainer.value) {
      return;
    }
    const el = logContainer.value.querySelector(`[data-line="${lineNo}"]`);
    if (el) {
      el.scrollIntoView({ block: 'start', behavior: 'smooth' });
    }
  };

  /** 点击步骤跳到该步骤首行日志 */
  const onStepClick = (idx: number | string) => {
    const step = logSteps.value[Number(idx)];
    if (!step) {
      return;
    }
    currentStepNo.value = step.stepNo;
    scrollToLine(step.logStartLine);
  };

  /** 图形视图点击节点：按 stepNo 定位并跳转到对应日志首行 */
  const onGraphSelect = (stepNo: number) => {
    const step = logSteps.value.find((s) => s.stepNo === stepNo);
    if (!step) {
      return;
    }
    currentStepNo.value = step.stepNo;
    scrollToLine(step.logStartLine);
  };

  /** 拉取任务步骤状态（历史回放 + 进行中初始状态） */
  const loadTaskSteps = async (taskId: Id): Promise<void> => {
    try {
      const res = await getTaskSteps(taskId);
      const steps = (res.data || [])
        .slice()
        .sort((a, b) => a.stepNo - b.stepNo);
      logSteps.value = steps;
      const running = steps.find((s) => s.status === 'running');
      currentStepNo.value = running?.stepNo || steps.length;
    } catch {
      logSteps.value = [];
    }
  };

  /** SSE step 事件：更新对应步骤状态 */
  const upsertStep = (step: TaskStep) => {
    const idx = logSteps.value.findIndex((s) => s.stepNo === step.stepNo);
    if (idx >= 0) {
      logSteps.value.splice(idx, 1, step);
    } else {
      logSteps.value.push(step);
      logSteps.value.sort((a, b) => a.stepNo - b.stepNo);
    }
    currentStepNo.value = step.stepNo;
  };

  const scrollToBottom = () => {
    if (logContainer.value) {
      logContainer.value.scrollTop = logContainer.value.scrollHeight;
    }
    autoScroll.value = true;
  };

  /** 用户上翻查看历史日志时暂停自动跟随，回到底部附近恢复 */
  const onLogScroll = () => {
    const el = logContainer.value;
    if (!el) {
      return;
    }
    autoScroll.value = el.scrollHeight - el.scrollTop - el.clientHeight < 40;
  };

  /** 错误/异常行高亮（复用严重度判定） */
  const isErrorLine = (line: TaskLogLine): boolean => levelOf(line) === 3;

  /** 该行所属步骤是否失败（用于失败步骤分隔标题标红） */
  const isFailedStepLine = (line: TaskLogLine): boolean => {
    if (!line.stepNo) {
      return false;
    }
    return (
      logSteps.value.find((s) => s.stepNo === line.stepNo)?.status === 'failed'
    );
  };

  /** 任务失败时自动定位到首个失败步骤的首行日志（每次打开抽屉仅触发一次） */
  const failedLocated = ref(false);
  const locateFailedStep = () => {
    if (failedLocated.value) {
      return;
    }
    const failed = logSteps.value.find((s) => s.status === 'failed');
    if (!failed) {
      return;
    }
    failedLocated.value = true;
    autoScroll.value = false;
    currentStepNo.value = failed.stepNo;
    nextTick(() => scrollToLine(failed.logStartLine));
  };

  // ---------- 长日志渲染窗口 / 下载 / 复制 ----------
  // 仅渲染最近 MAX_RENDER_LINES 行，避免超长日志一次性渲染大量 DOM 造成卡顿
  const MAX_RENDER_LINES = 2000;
  const showAllLines = ref(false);

  const logStartIndex = computed(() =>
    showAllLines.value || displayLines.value.length <= MAX_RENDER_LINES
      ? 0
      : displayLines.value.length - MAX_RENDER_LINES
  );
  const renderLogLines = computed(() =>
    displayLines.value.slice(logStartIndex.value)
  );
  const hiddenLineCount = computed(() => logStartIndex.value);

  const buildLogText = (): string =>
    logLines.value.map((l) => stripAnsi(l.content)).join('\n');

  const copyAllLogs = async () => {
    const text = buildLogText();
    if (!text) {
      return;
    }
    try {
      await copyToClipboard(text);
      Message.success(t('deployList.logCopySuccess'));
    } catch {
      Message.error(t('deployList.logCopyFailed'));
    }
  };

  const downloadLogs = () => {
    if (!logLines.value.length) {
      return;
    }
    const blob = new Blob([buildLogText()], {
      type: 'text/plain;charset=utf-8',
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `task-${logTaskId.value}-${
      logServiceName.value || 'deploy'
    }.log`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  };

  // ---------- 日志搜索 ----------
  const logSearch = reactive({ keyword: '', index: 0 });

  /** 命中行号列表（关键字不区分大小写） */
  const logMatches = computed(() => {
    const keyword = logSearch.keyword.trim().toLowerCase();
    if (!keyword) {
      return [];
    }
    const result: number[] = [];
    displayLines.value.forEach((line) => {
      if (line.content.toLowerCase().includes(keyword)) {
        result.push(line.lineNo);
      }
    });
    return result;
  });

  // 命中行号 Set：渲染每行都查 isMatchedLine，数组 includes 是 O(n)（原实现长日志 O(n²)）
  const matchedLineSet = computed(() => new Set(logMatches.value));

  const isMatchedLine = (line: TaskLogLine): boolean =>
    !!logSearch.keyword.trim() && matchedLineSet.value.has(line.lineNo);

  /** 跳转至上/下一条命中行（direction: 1 下一个 / -1 上一个 / 0 当前） */
  const jumpToMatch = (direction: number) => {
    const matches = logMatches.value;
    if (!matches.length) {
      return;
    }
    let next = logSearch.index + direction;
    if (next < 0) {
      next = matches.length - 1;
    }
    if (next >= matches.length) {
      next = 0;
    }
    logSearch.index = next;
    const target = matches[next];
    // 命中行落在隐藏区：展开全部后再滚动，避免跳转失效
    const firstVisible = renderLogLines.value[0]?.lineNo;
    if (firstVisible !== undefined && target < firstVisible) {
      showAllLines.value = true;
      nextTick(() => scrollToLine(target));
    } else {
      scrollToLine(target);
    }
  };

  const onSearchInput = () => {
    logSearch.index = 0;
    jumpToMatch(0);
  };

  // 已见行号集合 + 末行行号：appendLines 改增量追加（去重 O(1)、顺序到达不排序）。
  // 原实现每次调用重建 Set 并全量 sort，单行 SSE 事件也触发 O(n log n)，长日志下渲染卡顿
  const seenLineNos = new Set<number>();
  let lastAppendedLineNo = -1;

  const appendLines = (incoming: TaskLogLine[]) => {
    if (!incoming || incoming.length === 0) {
      return;
    }
    let appended = 0;
    let outOfOrder = false;
    for (const l of incoming) {
      // 按 lineNo 去重（历史回放与实时流/SSE 重连回放可能重叠）
      if (seenLineNos.has(l.lineNo)) {
        continue;
      }
      seenLineNos.add(l.lineNo);
      if (l.lineNo < lastAppendedLineNo) {
        outOfOrder = true;
      }
      lastAppendedLineNo = l.lineNo;
      logLines.value.push(l);
      appended += 1;
    }
    if (!appended) {
      return;
    }
    // SSE 与回放接口均按行号升序推：仅乱序（罕见）时整表重排一次
    if (outOfOrder) {
      logLines.value.sort((a, b) => a.lineNo - b.lineNo);
    }
    if (autoScroll.value) {
      nextTick(scrollToBottom);
    }
  };

  // SSE 生命周期统一交给 useLogStream：connect 前关旧流、断开指数退避重连（上限后转手动）、卸载自动关。
  // 放在日志辅助函数之后：open/onEnd 回调直接引用 appendLines、upsertStep、locateFailedStep
  const logStream = useLogStream({
    open: (ctx) =>
      openLogStream(logTaskId.value, {
        onLog: (line) => {
          appendLines([line]);
        },
        onStep: (step) => {
          upsertStep(step);
        },
        onEnd: (status) => {
          ctx.onEnd(status);
        },
        onError: () => {
          ctx.onError();
        },
        onOpen: () => {
          ctx.onOpen();
        },
      }),
    onEnd: (payload) => {
      // 任务终态由后端 end 事件带回：刷新行状态、失败任务定位失败步骤
      const status = typeof payload === 'string' ? payload : '';
      if (status) {
        logTaskStatus.value = status;
      }
      emit('refresh');
      if (status === 'failed') {
        locateFailedStep();
      }
    },
  });
  const { status: logStreamStatus, retryCount: logStreamRetryCount } =
    logStream;
  // 断线可见：重连中/重试超限均在日志区显示断线条 + 手动重连入口
  const logStreamLost = computed(
    () =>
      props.visible &&
      (logStreamStatus.value === 'reconnecting' ||
        logStreamStatus.value === 'failed')
  );

  // 开流序号：快速连续切任务时，旧任务的异步步骤/回放链后到会把旧日志推入新任务视图
  let streamOpenSeq = 0;

  const startLogStream = async (task: TaskItem) => {
    const openSeq = ++streamOpenSeq;
    // 抽屉未关直接切任务：先断开上一条流（已结束任务走回放不重连，否则残留旧连接持续推日志）
    logStream.disconnect();
    logTaskId.value = task.id;
    logServiceName.value = task.serviceName;
    logTaskStatus.value = task.status;
    logLines.value = [];
    logSteps.value = [];
    segCache.clear();
    seenLineNos.clear();
    lastAppendedLineNo = -1;
    currentStepNo.value = 0;
    logSearch.keyword = '';
    logSearch.index = 0;
    showAllLines.value = false;
    failedLocated.value = false;

    // 步骤进度（已结束任务=回放；进行中=初始状态，后续由 SSE step 事件更新）
    // 失败任务需等待步骤状态就绪后自动定位失败步骤，故此处 await
    await loadTaskSteps(task.id);
    if (openSeq !== streamOpenSeq) {
      return;
    }

    // 已结束任务：直接回放历史日志
    if (isTaskFinished(task.status)) {
      try {
        const res = await fetchTaskLogs(task.id, 0);
        if (openSeq === streamOpenSeq) {
          appendLines(res.data || []);
        }
      } catch {
        // 请求层已统一提示
      }
      if (task.status === 'failed') {
        locateFailedStep();
      }
      return;
    }

    // 进行中任务：先拉历史增量，再建立 SSE 实时流
    try {
      const res = await fetchTaskLogs(task.id, 0);
      if (openSeq === streamOpenSeq) {
        appendLines(res.data || []);
      }
    } catch {
      // 忽略，继续 SSE
    }
    if (openSeq !== streamOpenSeq) {
      return;
    }

    // connect 内部保证先关旧流：重开抽屉不会再叠加第二条连接产生重复行
    logStream.connect();
  };

  /**
   * 打开抽屉或切换任务时开流。
   * 同一任务重复打开也要重跑：抽屉关闭只 disconnect，重开需要重新回放并续流
   */
  watch(
    () => [props.visible, props.task] as const,
    ([shown, task]) => {
      if (shown && task) {
        startLogStream(task);
      }
    }
  );
</script>

<style scoped lang="less">
  /* 抽屉内容由 teleport 挂到 body，样式必须留在组件顶层作用域（不能嵌在页面根类下） */
  .log-match-count {
    color: var(--color-text-3);
    font-size: 12px;
  }

  .log-line-match {
    background-color: rgb(22 93 255 / 20%);

    .log-content {
      color: #7cb0ff;
    }
  }

  .log-line-error {
    background-color: rgb(245 63 63 / 12%);
  }

  .log-line-error .log-content {
    color: #ff7d7d;
  }

  .log-container :deep(.arco-empty-description) {
    color: #86909c;
  }

  .log-steps {
    margin-bottom: 12px;
    padding: 12px 8px;
    background: var(--color-fill-1);
    border: 1px solid var(--color-border-2);
    border-radius: 4px;

    .step-cost {
      margin-left: 4px;
      color: var(--color-text-4);
      font-size: 12px;
    }

    .step-cost-error {
      color: rgb(var(--red-6));
    }
  }

  .step-waterfall {
    margin-bottom: 12px;
    padding: 10px 12px;
    background: var(--color-fill-1);
    border: 1px solid var(--color-border-2);
    border-radius: 4px;

    .swf-title {
      margin-bottom: 8px;
      color: var(--color-text-2);
      font-weight: 500;
      font-size: 12px;
    }

    .swf-row {
      display: flex;
      gap: 10px;
      align-items: center;
      margin-bottom: 6px;

      &:last-child {
        margin-bottom: 0;
      }
    }

    .swf-name {
      flex-shrink: 0;
      width: 180px;
      overflow: hidden;
      color: var(--color-text-2);
      font-size: 12px;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .swf-track {
      flex: 1;
      height: 12px;
      overflow: hidden;
      background: var(--color-fill-3);
      border-radius: 3px;
    }

    .swf-axis {
      display: flex;
      justify-content: space-between;
      margin-top: 4px;
      padding-right: 82px;
      // 两侧刻度对齐轨道区域（跳过步骤名 180px + 间距）
      padding-left: 190px;
      color: var(--color-text-4);
      font-size: 11px;
    }

    .swf-bar {
      height: 100%;
      border-radius: 3px;
      transition: width 0.3s ease;

      &.swf-bar-success {
        background: rgb(var(--green-6));
      }

      &.swf-bar-failed {
        background: rgb(var(--red-6));
      }

      &.swf-bar-running {
        background: rgb(var(--arcoblue-6));
      }
    }

    .swf-cost {
      flex-shrink: 0;
      width: 72px;
      color: var(--color-text-4);
      font-size: 12px;
      text-align: right;
      font-variant-numeric: tabular-nums;
    }

    .step-cost-error {
      color: rgb(var(--red-6));
    }
  }

  .log-steps-summary {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 6px;
    color: var(--color-text-3);
    font-size: 12px;
  }

  .log-toolbar {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
  }

  .log-line-count {
    color: #86909c;
    font-size: 12px;
  }

  .log-toolbar-sub {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 12px;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
  }

  // 工具栏按钮：开关型按钮激活时高亮描边提示状态（按钮均带文字，图标仅辅助识别）
  .log-icon-btn {
    color: var(--color-text-2);

    &.log-icon-btn-active {
      color: rgb(var(--arcoblue-6));
      background-color: var(--color-fill-2);

      :deep(.arco-btn-icon) {
        color: rgb(var(--arcoblue-6));
      }
    }
  }

  .log-truncated {
    display: flex;
    gap: 8px;
    align-items: center;
    justify-content: center;
    margin-bottom: 8px;
    padding: 6px;
    color: var(--color-text-3);
    font-size: 12px;
    background-color: var(--color-fill-1);
    border: 1px dashed var(--color-border-3);
    border-radius: 4px;
  }

  .log-container {
    height: calc(100vh - 200px);
    padding: 12px;
    overflow: auto;
    font-size: 12px;
    font-family: 'JetBrains Mono', 'Fira Code', Consolas, monospace;
    line-height: 20px;
    background-color: #1d2129;
    border-radius: 4px;

    .log-line {
      display: flex;
      gap: 8px;

      .log-line-no {
        flex-shrink: 0;
        width: 48px;
        color: #4e5969;
        text-align: right;
        user-select: none;
      }

      .log-time {
        flex-shrink: 0;
        // 定宽保证时间戳列对齐（后端格式 yyyy-MM-dd HH:mm:ss，19 字符）
        width: 148px;
        overflow: hidden;
        color: #4e5969;
        white-space: pre;
        user-select: none;
        font-variant-numeric: tabular-nums;
      }

      .log-content {
        color: #c9d1d9;
        white-space: pre-wrap;
        word-break: break-all;
      }
    }

    .step-line {
      border-left: 2px solid transparent;
    }

    .step-line-active {
      border-left-color: rgb(var(--arcoblue-6));
    }

    .step-divider {
      margin: 8px 0 4px;
      padding-left: 8px;
      color: rgb(var(--arcoblue-6));
      font-weight: 500;
      border-left: 2px solid rgb(var(--arcoblue-6));
      user-select: none;
    }

    .step-divider-failed {
      color: rgb(var(--red-6));
      border-left-color: rgb(var(--red-6));
    }
  }
</style>
