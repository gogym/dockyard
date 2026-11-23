<template>
  <a-drawer
    v-model:visible="visible"
    :title="`${serviceName} · ${t('statusPage.logsTitle')}`"
    :width="760"
    :footer="false"
    unmount-on-close
    @close="onClose"
  >
    <div class="container-log-toolbar">
      <a-space :size="8" wrap>
        <!-- 追踪开关：勾选建立 SSE 实时流（docker logs -f），取消即断开回拉取模式 -->
        <a-checkbox
          v-model="following"
          :disabled="loading"
          @change="onFollowingChange"
        >
          {{ t('statusPage.follow') }}
        </a-checkbox>
        <span v-if="following" class="follow-badge">
          <icon-loading spin />
          {{ t('statusPage.following') }}
        </span>
        <a-button
          size="mini"
          type="text"
          :loading="loading"
          :disabled="following"
          @click="fetchLogs"
        >
          <template #icon><icon-refresh /></template>
          {{ t('statusPage.refresh') }}
        </a-button>
        <a-button
          size="mini"
          type="text"
          class="follow-icon-btn"
          :class="{ 'follow-icon-btn-active': autoScroll }"
          @click="autoScroll = !autoScroll"
        >
          <template #icon><icon-arrow-down /></template>
          {{ t('statusPage.autoScroll') }}
        </a-button>
        <span class="log-line-count">{{
          t('deployList.logLines', { count: lines.length })
        }}</span>
      </a-space>
    </div>
    <!-- 断线可见：SSE 断开自动重连中/重试超限时给出显式提示与手动重连入口 -->
    <LogStreamBanner
      v-if="streamLost"
      :status="streamStatus"
      :retry-count="streamRetryCount"
      @reconnect="logStream.reconnect()"
    />
    <div ref="logContainer" class="container-log-body">
      <div v-for="(line, i) in renderLines" :key="i" class="log-line">
        <span class="log-content"
          ><span
            v-for="(seg, si) in segmentsOf(line)"
            :key="si"
            :style="segmentStyle(seg)"
            >{{ seg.text }}</span
          ></span
        >
      </div>
      <a-empty
        v-if="!loading && lines.length === 0"
        :description="t('statusPage.logEmpty')"
        style="margin-top: 80px"
      />
    </div>
  </a-drawer>
</template>

<script setup lang="ts">
  import { ref, computed, watch, nextTick } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import { fetchContainerLogs, openContainerLogStream } from '@/api/deploy';
  import { useLogStream } from '@/hooks/use-log-stream';
  import { parseAnsi, segmentStyle, type AnsiSegment } from '@/utils/ansi';
  import LogStreamBanner from '@/components/log-stream-banner/index.vue';
  import type { Id } from '@/api/id';

  const props = defineProps<{
    visible: boolean;
    serverId: Id | null;
    serviceId: Id | null;
    serviceName: string;
  }>();

  const emit = defineEmits<{ (e: 'update:visible', value: boolean): void }>();

  const { t } = useI18n();

  /** 渲染行数上限：超出丢弃最早行，避免长时间追踪撑爆 DOM */
  const MAX_LINES = 5000;
  /** 拉取模式每次取最近行数 */
  const TAIL_LINES = 500;

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  const loading = ref(false);
  const following = ref(false);
  const autoScroll = ref(true);
  const lines = ref<string[]>([]);
  const logContainer = ref<HTMLElement>();

  const renderLines = computed(() => lines.value);

  /** ANSI 转义序列分段（容器日志普遍带颜色码） */
  const segmentsOf = (line: string): AnsiSegment[] => parseAnsi(line);

  const scrollToBottom = () => {
    nextTick(() => {
      const el = logContainer.value;
      if (el && autoScroll.value) {
        el.scrollTop = el.scrollHeight;
      }
    });
  };

  /** 开启追踪时不再立即清空（避免"先清空再显示"的闪烁），
   * 改为收到首条流式日志时在同一回调内原子替换，空状态不会闪现 */
  let pendingReplace = false;

  const appendLine = (line: string) => {
    if (pendingReplace) {
      lines.value = [];
      pendingReplace = false;
    }
    lines.value.push(line);
    if (lines.value.length > MAX_LINES) {
      lines.value.splice(0, lines.value.length - MAX_LINES);
    }
    scrollToBottom();
  };

  // SSE 生命周期与部署任务日志共用 useLogStream：connect 前先关旧流，
  // 断开走指数退避重连（上限后转手动），卸载自动关闭
  const logStream = useLogStream({
    open: (ctx) =>
      openContainerLogStream(props.serverId!, props.serviceId!, TAIL_LINES, {
        onLog: appendLine,
        onEnd: () => {
          ctx.onEnd();
        },
        onError: () => {
          ctx.onError();
        },
        onOpen: () => {
          ctx.onOpen();
        },
      }),
    onEnd: () => {
      if (following.value) {
        // 后端主动结束（服务未运行等）：回落拉取模式并提示
        following.value = false;
        Message.warning(t('statusPage.followEnded'));
      }
    },
  });
  const { status: streamStatus, retryCount: streamRetryCount } = logStream;
  // 断线可见：重连中/重试超限均显示断线条 + 手动重连按钮
  const streamLost = computed(
    () =>
      following.value &&
      (streamStatus.value === 'reconnecting' || streamStatus.value === 'failed')
  );

  const startStream = () => {
    if (!props.serverId || !props.serviceId) {
      return;
    }
    // 追踪从最近一段开始回放再实时跟随（tail 由后端裁剪）；connect 内部保证先关旧流
    logStream.connect();
  };

  const closeStream = () => {
    logStream.disconnect();
  };

  const fetchLogs = async () => {
    if (!props.serverId || !props.serviceId) {
      return;
    }
    loading.value = true;
    try {
      const res = await fetchContainerLogs(
        props.serverId,
        props.serviceId,
        TAIL_LINES
      );
      lines.value = res.data?.lines || [];
      scrollToBottom();
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const onFollowingChange = (
    value: boolean | (string | number | boolean)[]
  ) => {
    if (value === true) {
      // 保留当前日志，待 SSE 首行到达再替换，消除清空-重显的闪烁
      pendingReplace = true;
      startStream();
    } else {
      pendingReplace = false;
      closeStream();
    }
  };

  const onClose = () => {
    closeStream();
    following.value = false;
    pendingReplace = false;
    lines.value = [];
  };

  watch(
    () => props.visible,
    (value) => {
      if (value) {
        lines.value = [];
        following.value = false;
        pendingReplace = false;
        fetchLogs();
      } else {
        onClose();
      }
    }
  );
  // 卸载时的流清理由 useLogStream 内部完成
</script>

<style scoped lang="less">
  // 抽屉内容 teleport 到 body，样式置于 scoped 顶层
  .container-log-toolbar {
    display: flex;
    align-items: center;
    margin-bottom: 8px;
  }

  .follow-badge {
    display: inline-flex;
    gap: 4px;
    align-items: center;
    color: rgb(var(--green-6));
    font-size: 12px;
  }

  .follow-icon-btn {
    color: var(--color-text-2);

    &.follow-icon-btn-active {
      color: rgb(var(--arcoblue-6));
      background-color: rgb(var(--arcoblue-6) 0.08);
    }
  }

  .log-line-count {
    color: var(--color-text-3);
    font-size: 12px;
  }

  .container-log-body {
    height: calc(100vh - 140px);
    padding: 12px;
    overflow: auto;
    background-color: #1d2129;
    border-radius: 4px;
  }

  .log-line {
    padding: 1px 0;
    font-size: 12px;
    font-family: 'JetBrains Mono', Consolas, monospace;
    line-height: 20px;
    white-space: pre-wrap;
    word-break: break-all;

    .log-content {
      color: #c9d1d9;
    }
  }
</style>
