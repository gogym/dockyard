<template>
  <a-dropdown
    trigger="click"
    position="br"
    :popup-max-height="false"
    @open="loadNotices()"
  >
    <span class="header-icon notice-toggle" :title="t('layout.notice.title')">
      <a-badge :count="unreadCount" :dot="unreadCount > 0" :max-count="99">
        <icon-notification />
      </a-badge>
    </span>
    <template #content>
      <div class="notice-panel">
        <div class="notice-header">
          <span class="notice-title">{{ t('layout.notice.title') }}</span>
          <div class="notice-actions">
            <a-button
              v-if="unreadCount"
              size="mini"
              type="text"
              @click="markRead"
            >
              {{ t('layout.notice.markAllRead') }}
            </a-button>
            <a-button
              size="mini"
              type="text"
              :loading="loading"
              @click="refresh"
            >
              <template #icon><icon-refresh /></template>
              {{ t('layout.notice.refresh') }}
            </a-button>
          </div>
        </div>

        <a-spin :loading="loading && !items.length" class="notice-body">
          <div v-if="!items.length" class="notice-empty">
            <icon-check-circle
              :style="{ fontSize: '28px', color: 'rgb(var(--green-6))' }"
            />
            <span>{{ t('layout.notice.empty') }}</span>
          </div>
          <ul v-else class="notice-list">
            <li
              v-for="item in items"
              :key="`${item.type}-${item.task.id}`"
              class="notice-item"
              @click="openDetail(item)"
            >
              <span
                class="notice-dot"
                :class="[{ unread: isUnread(item) }, item.type]"
              />
              <div class="notice-main">
                <div class="notice-line">
                  <a-tag :color="noticeTagColor(item.type)" size="small">
                    {{ noticeTagLabel(item.type) }}
                  </a-tag>
                  <span class="notice-service" :title="item.task.serviceName">
                    {{ item.task.serviceName }}
                  </span>
                </div>
                <div class="notice-sub">
                  <span>{{ item.task.serverName }}</span>
                  <span class="notice-time">{{ item.task.createdAt }}</span>
                </div>
              </div>
              <icon-right class="notice-arrow" />
            </li>
          </ul>
        </a-spin>

        <div class="notice-footer" @click="goAll">
          {{ t('layout.notice.viewAll') }}
        </div>
      </div>
    </template>
  </a-dropdown>

  <!-- 消息详情弹窗：点击通知项后展示任务关键信息，再决定是否跳任务列表 -->
  <a-modal
    v-model:visible="detailVisible"
    :title="t('layout.notice.detail')"
    :width="520"
    unmount-on-close
  >
    <template v-if="detailItem">
      <div class="detail-head">
        <a-tag :color="noticeTagColor(detailItem.type)">
          {{ noticeTagLabel(detailItem.type) }}
        </a-tag>
        <StatusTag kind="task" :value="detailItem.task.status" />
      </div>
      <div v-if="detailItem.task.errorMsg" class="detail-error">
        <span class="detail-error-label">{{
          t('layout.notice.errorReason')
        }}</span>
        <span>{{ detailItem.task.errorMsg }}</span>
      </div>
      <a-descriptions :column="2" size="medium">
        <a-descriptions-item :label="t('layout.notice.service')">
          {{ detailItem.task.serviceName }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.server')">
          {{ detailItem.task.serverName }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.action')">
          <StatusTag kind="action" :value="detailItem.task.action" />
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.version')">
          {{ detailItem.task.deployTag || '-' }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.trigger')">
          <StatusTag kind="trigger" :value="detailItem.task.triggerType" />
          <span class="detail-trigger-by">{{ detailItem.task.triggerBy }}</span>
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.cost')">
          {{ formatCost(detailItem.task.costMs) }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.createdAt')">
          {{ detailItem.task.createdAt }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.startedAt')">
          {{ detailItem.task.startTime || '-' }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('layout.notice.endedAt')" :span="2">
          {{ detailItem.task.endTime || '-' }}
        </a-descriptions-item>
      </a-descriptions>
    </template>
    <template #footer>
      <a-button @click="detailVisible = false">{{
        t('layout.notice.close')
      }}</a-button>
      <a-button type="primary" @click="viewTask">
        {{ t('layout.notice.viewTask') }}
      </a-button>
    </template>
  </a-modal>
</template>

<script setup lang="ts">
  /**
   * 站内通知中心：轮询待审批任务、最近失败与最近成功任务，点击直达任务日志。
   * 与 service 级 webhook（推送到群机器人）互补，覆盖“人在系统内”的提醒场景。
   */
  import { ref, computed, onMounted } from 'vue';
  import { BADGE_POLL_INTERVAL_MS } from '@/constants';
  import { useRouter } from 'vue-router';
  import { useI18n } from 'vue-i18n';
  import { pageTasks, type TaskItem } from '@/api/deploy';
  import { useApprovalBadge } from '@/hooks/approval-badge';
  import { usePolling } from '@/hooks/use-polling';
  import { formatCost } from '@/utils';
  import StatusTag from '@/components/status-tag/index.vue';

  interface NoticeItem {
    type: 'approval' | 'failed' | 'success';
    task: TaskItem;
  }

  const router = useRouter();
  const { t } = useI18n();
  // 待审批红点与布局入口共享同一份数据（本组件是唯一轮询源）
  const { pendingApprovalCount } = useApprovalBadge();

  const loading = ref(false);
  const items = ref<NoticeItem[]>([]);

  // ==================== 已读状态（按任务粒度，localStorage 持久化） ====================
  // 未读 = 还没在面板里看过该任务；打开面板即全部标记已读，
  // 新产生的失败/待审批任务（新任务 ID）重新计为未读，轮询不影响已读状态
  const READ_STORAGE_KEY = 'notify.readTaskKeys';
  const READ_KEYS_LIMIT = 500;

  const loadReadKeys = (): Set<string> => {
    try {
      const raw = localStorage.getItem(READ_STORAGE_KEY);
      return new Set(raw ? (JSON.parse(raw) as string[]) : []);
    } catch {
      return new Set<string>();
    }
  };
  const readKeys = ref<Set<string>>(loadReadKeys());

  const persistReadKeys = () => {
    try {
      localStorage.setItem(
        READ_STORAGE_KEY,
        JSON.stringify([...readKeys.value])
      );
    } catch {
      // 存储异常不影响主流程
    }
  };

  const readKeyOf = (item: NoticeItem) => `${item.type}-${item.task.id}`;
  const isUnread = (item: NoticeItem) => !readKeys.value.has(readKeyOf(item));

  const unreadCount = computed(
    () => items.value.filter((item) => isUnread(item)).length
  );

  /** 通知类型→标签颜色/文案：待审批橙、成功绿、失败红；文案 key 与 type 同名 */
  const NOTICE_TAG_COLOR: Record<NoticeItem['type'], string> = {
    approval: 'orange',
    failed: 'red',
    success: 'green',
  };
  const noticeTagColor = (type: NoticeItem['type']): string =>
    NOTICE_TAG_COLOR[type];
  const noticeTagLabel = (type: NoticeItem['type']): string =>
    t(`layout.notice.${type}`);

  /** 拉取通知；silent=轮询静默，失败不逐条弹 toast（30s 轮询会形成错误风暴），由请求层聚合提示 */
  const loadNotices = async (silent = false) => {
    loading.value = true;
    try {
      // 并行拉取待审批、最近失败与最近成功（各取前 10 条）；requestKey 取消上一轮在途请求，避免慢响应回写覆盖
      const [approvalRes, failedRes, successRes] = await Promise.all([
        pageTasks(
          { status: 'awaiting_approval', pageNum: 1, pageSize: 10 },
          {
            requestKey: 'notice-approval',
            customConfig: { showError: !silent },
          }
        ),
        pageTasks(
          { status: 'failed', pageNum: 1, pageSize: 10 },
          { requestKey: 'notice-failed', customConfig: { showError: !silent } }
        ),
        pageTasks(
          { status: 'success', pageNum: 1, pageSize: 10 },
          { requestKey: 'notice-success', customConfig: { showError: !silent } }
        ),
      ]);
      const list: NoticeItem[] = [];
      (approvalRes.data?.list || []).forEach((task) =>
        list.push({ type: 'approval', task })
      );
      (failedRes.data?.list || []).forEach((task) =>
        list.push({ type: 'failed', task })
      );
      (successRes.data?.list || []).forEach((task) =>
        list.push({ type: 'success', task })
      );
      // 同步待审批红点（布局入口读共享状态，不再单独轮询）
      pendingApprovalCount.value = approvalRes.data?.total || 0;
      // 按创建时间倒序，保持最新在前
      list.sort((a, b) => (a.task.createdAt < b.task.createdAt ? 1 : -1));
      items.value = list;
    } catch {
      // 静默轮询失败不打扰用户；非静默由请求层统一提示
    } finally {
      loading.value = false;
    }
  };

  const refresh = () => loadNotices();

  const noticePolling = usePolling(() => loadNotices(true), {
    intervalMs: BADGE_POLL_INTERVAL_MS,
  });

  /** 把当前可见条目全部标记已读：「全部已读」按钮专用 */
  const markRead = () => {
    if (!items.value.length) {
      return;
    }
    const next = new Set(readKeys.value);
    items.value.forEach((item) => next.add(readKeyOf(item)));
    // 防膨胀：超出上限时只保留当前可见条目（旧任务已不在面板查询范围内）
    if (next.size > READ_KEYS_LIMIT) {
      next.clear();
      items.value.forEach((item) => next.add(readKeyOf(item)));
    }
    readKeys.value = next;
    persistReadKeys();
  };

  // ---------- 消息详情弹窗：点击单条 → 标记该条已读 + 弹出详情 ----------
  const detailVisible = ref(false);
  const detailItem = ref<NoticeItem | null>(null);

  /** 单条已读：只把点击的这条加入已读集，其余未读保持红点 */
  const markOneRead = (item: NoticeItem) => {
    const key = readKeyOf(item);
    if (readKeys.value.has(key)) {
      return;
    }
    const next = new Set(readKeys.value);
    next.add(key);
    readKeys.value = next;
    persistReadKeys();
  };

  const openDetail = (item: NoticeItem) => {
    markOneRead(item);
    detailItem.value = item;
    detailVisible.value = true;
  };

  const goTask = (item: NoticeItem) => {
    router.push({
      path: '/deploy/list',
      query: { status: item.task.status, taskId: String(item.task.id) },
    });
  };

  /** 从详情弹窗跳转任务列表（定位到该任务） */
  const viewTask = () => {
    if (!detailItem.value) {
      return;
    }
    goTask(detailItem.value);
    detailVisible.value = false;
  };

  const goAll = () => {
    router.push({ path: '/deploy/list' });
  };

  onMounted(() => {
    loadNotices();
    // 30s 未读轮询：页面隐藏自动暂停（后台标签页无需通知新鲜度）、卸载自动清理、静默失败
    noticePolling.start();
  });
</script>

<style scoped lang="less">
  .notice-toggle {
    font-size: 17px;
  }

  .notice-panel {
    width: 340px;
    overflow: hidden;
    background-color: var(--color-bg-2);
    border-radius: 8px;
    box-shadow: 0 4px 10px rgb(0 0 0 / 10%);
  }

  .notice-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 14px;
    border-bottom: 1px solid var(--color-border-2);

    .notice-title {
      color: var(--color-text-1);
      font-weight: 600;
      font-size: 14px;
    }

    .notice-actions {
      display: flex;
      gap: 4px;
      align-items: center;
    }
  }

  .detail-head {
    display: flex;
    gap: 8px;
    align-items: center;
    margin-bottom: 12px;
  }

  .detail-error {
    display: flex;
    gap: 8px;
    margin-bottom: 12px;
    padding: 8px 12px;
    color: rgb(var(--red-6));
    font-size: 13px;
    word-break: break-all;
    background-color: rgb(var(--red-1));
    border-radius: 4px;

    .detail-error-label {
      flex-shrink: 0;
      font-weight: 500;
    }
  }

  .detail-trigger-by {
    margin-left: 4px;
    color: var(--color-text-2);
  }

  .notice-body {
    display: block;
    max-height: 360px;
    overflow-y: auto;
  }

  .notice-empty {
    display: flex;
    flex-direction: column;
    gap: 8px;
    align-items: center;
    padding: 40px 0;
    color: var(--color-text-3);
    font-size: 13px;
  }

  .notice-list {
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .notice-item {
    display: flex;
    gap: 10px;
    align-items: center;
    padding: 10px 14px;
    cursor: pointer;
    transition: background-color 0.2s;

    &:hover {
      background-color: var(--color-fill-2);
    }

    .notice-dot {
      flex-shrink: 0;
      width: 8px;
      height: 8px;
      border-radius: 50%;
      // 圆点即未读标记：已读消息隐藏（透明占位保持对齐），新失败/待审批任务重新显示
      opacity: 0;

      &.unread {
        opacity: 1;
      }

      &.approval {
        background-color: rgb(var(--orange-6));
      }

      &.failed {
        background-color: rgb(var(--red-6));
      }

      &.success {
        background-color: rgb(var(--green-6));
      }
    }

    .notice-main {
      flex: 1;
      min-width: 0;
    }

    .notice-line {
      display: flex;
      gap: 8px;
      align-items: center;

      .notice-service {
        flex: 1;
        overflow: hidden;
        color: var(--color-text-1);
        font-size: 13px;
        white-space: nowrap;
        text-overflow: ellipsis;
      }
    }

    .notice-sub {
      display: flex;
      justify-content: space-between;
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;

      .notice-time {
        margin-left: 8px;
      }
    }

    .notice-arrow {
      color: var(--color-text-4);
      font-size: 12px;
    }
  }

  .notice-footer {
    padding: 10px;
    color: rgb(var(--primary-6));
    font-size: 13px;
    text-align: center;
    border-top: 1px solid var(--color-border-2);
    cursor: pointer;

    &:hover {
      background-color: var(--color-fill-2);
    }
  }
</style>
