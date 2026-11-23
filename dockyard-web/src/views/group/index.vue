<template>
  <div class="container">
    <a-card :bordered="false" class="general-card">
      <template #title>
        <div class="page-header">
          <span class="page-title">{{ t('groupList.title') }}</span>
        </div>
      </template>
      <template #extra>
        <a-space>
          <a-button @click="openRuns()">
            <template #icon><icon-history /></template>
            {{ t('groupList.runs') }}
          </a-button>
          <a-button
            v-if="has(['group:edit'])"
            type="primary"
            @click="openCreate"
          >
            <template #icon><icon-plus /></template>
            {{ t('groupList.create') }}
          </a-button>
        </a-space>
      </template>
      <div class="page-desc">{{ t('groupList.description') }}</div>

      <a-table
        :data="groups"
        :loading="loading"
        :pagination="false"
        :bordered="{ cell: true }"
        row-key="id"
        size="medium"
      >
        <template #columns>
          <a-table-column
            :title="t('groupList.colName')"
            data-index="name"
            :width="180"
            ellipsis
            tooltip
          />
          <a-table-column :title="t('groupList.colItems')" :width="360">
            <template #cell="{ record }">
              <div class="item-tags">
                <a-tag
                  v-for="(item, idx) in record.items"
                  :key="idx"
                  size="small"
                  color="arcoblue"
                >
                  {{ idx + 1 }}. {{ serviceNameOf(item.serviceId) }}
                </a-tag>
                <span v-if="!record.items?.length" class="items-empty">-</span>
              </div>
            </template>
          </a-table-column>
          <a-table-column :title="t('groupList.colStatus')" :width="90">
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('groupList.statusEnabled')"
                :label-off="t('groupList.statusDisabled')"
              />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('groupList.colRemark')"
            data-index="remark"
            ellipsis
            tooltip
          >
            <template #cell="{ record }">{{ record.remark || '-' }}</template>
          </a-table-column>
          <a-table-column
            :title="t('groupList.colUpdatedAt')"
            data-index="updatedAt"
            :width="170"
          />
          <a-table-column :title="t('common.operation')" :width="260">
            <template #cell="{ record }">
              <a-space>
                <a-button
                  v-if="has(['group:publish'])"
                  size="mini"
                  type="primary"
                  :disabled="record.status !== 1"
                  @click="onPublish(record)"
                >
                  {{ t('groupList.publish') }}
                </a-button>
                <a-button size="mini" type="text" @click="openRuns(record.id)">
                  {{ t('groupList.runs') }}
                </a-button>
                <a-button
                  v-if="has(['group:edit'])"
                  size="mini"
                  type="text"
                  @click="openEdit(record)"
                >
                  {{ t('groupList.edit') }}
                </a-button>
                <a-button
                  v-if="has(['group:delete'])"
                  size="mini"
                  type="text"
                  status="danger"
                  @click="onConfirmDelete(record)"
                >
                  {{ t('groupList.delete') }}
                </a-button>
              </a-space>
            </template>
          </a-table-column>
        </template>
      </a-table>
      <EmptyState
        v-if="!loading && groups.length === 0"
        :description="t('groupList.emptyDesc')"
      />
    </a-card>

    <!-- 新建 / 编辑编排组 -->
    <a-modal
      v-model:visible="editVisible"
      :title="
        form.id ? t('groupList.formTitleEdit') : t('groupList.formTitleCreate')
      "
      :on-before-ok="submitEdit"
      :ok-loading="submitting"
      :ok-text="t('layout.confirm')"
      :cancel-text="t('layout.cancel')"
      :width="720"
      unmount-on-close
    >
      <a-form :model="{}" layout="vertical">
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item :label="t('groupList.formName')" required>
              <a-input
                v-model="form.name"
                :max-length="64"
                :placeholder="t('groupList.formNamePh')"
                allow-clear
              />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="t('groupList.formStatus')">
              <a-radio-group v-model="form.status">
                <a-radio :value="1">{{ t('groupList.statusEnabled') }}</a-radio>
                <a-radio :value="0">{{
                  t('groupList.statusDisabled')
                }}</a-radio>
              </a-radio-group>
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item
          :label="t('groupList.formFailPolicy')"
          :help="
            form.failPolicy === 'continue'
              ? t('groupList.failPolicyContinueHint')
              : t('groupList.failPolicyAbortHint')
          "
        >
          <a-radio-group v-model="form.failPolicy">
            <a-radio value="abort">{{
              t('groupList.failPolicyAbort')
            }}</a-radio>
            <a-radio value="continue">{{
              t('groupList.failPolicyContinue')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item :label="t('groupList.formRemark')">
          <a-input
            v-model="form.remark"
            :max-length="255"
            :placeholder="t('groupList.formRemarkPh')"
            allow-clear
          />
        </a-form-item>
        <a-form-item :label="t('groupList.formItems')">
          <div class="item-list">
            <div v-for="(item, idx) in form.items" :key="idx" class="item-row">
              <span class="item-index">{{ idx + 1 }}</span>
              <a-select
                v-model="item.serviceId"
                class="item-select service"
                :placeholder="t('groupList.itemServicePh')"
                allow-search
                @change="(value: unknown) => onItemServiceChange(item, value as number | undefined)"
              >
                <a-option v-for="svc in services" :key="svc.id" :value="svc.id">
                  {{ svc.displayName || svc.name }}
                </a-option>
              </a-select>
              <a-select
                v-model="item.serverId"
                class="item-select server"
                :placeholder="t('groupList.itemServerPh')"
                allow-search
                allow-clear
              >
                <a-option
                  v-for="srv in deployableServers"
                  :key="srv.id"
                  :value="srv.id"
                >
                  {{ srv.name }}
                </a-option>
              </a-select>
              <a-input
                v-model="item.tag"
                class="item-tag"
                :placeholder="t('groupList.itemTagPh')"
                allow-clear
              />
              <a-space :size="2">
                <a-button
                  size="mini"
                  type="text"
                  :disabled="idx === 0"
                  @click="moveItem(idx, -1)"
                >
                  <template #icon><icon-up /></template>
                </a-button>
                <a-button
                  size="mini"
                  type="text"
                  :disabled="idx === form.items.length - 1"
                  @click="moveItem(idx, 1)"
                >
                  <template #icon><icon-down /></template>
                </a-button>
                <a-button
                  size="mini"
                  type="text"
                  status="danger"
                  @click="removeItem(idx)"
                >
                  <template #icon><icon-delete /></template>
                </a-button>
              </a-space>
            </div>
            <a-button size="small" type="dashed" long @click="addItem">
              <template #icon><icon-plus /></template>
              {{ t('groupList.addItem') }}
            </a-button>
          </div>
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 发布记录 -->
    <a-drawer
      v-model:visible="runsVisible"
      :title="runsTitle"
      :width="720"
      :footer="false"
      unmount-on-close
    >
      <a-select
        v-model="runsGroupId"
        class="runs-filter"
        allow-clear
        @change="reloadRuns"
      >
        <a-option :value="0">{{ t('groupList.runsAll') }}</a-option>
        <a-option v-for="grp in groups" :key="grp.id" :value="grp.id">{{
          grp.name
        }}</a-option>
      </a-select>

      <a-spin :loading="runsLoading" class="runs-body">
        <div v-for="run in runs" :key="run.id" class="run-card">
          <div class="run-head">
            <span class="run-name">{{ run.groupName }}</span>
            <StatusTag
              kind="task"
              :value="run.status"
              :label="runStatusLabel(run.status)"
            />
          </div>
          <div class="run-meta">
            {{ t('groupList.runTriggerBy') }}: {{ run.triggerBy }}
            <template v-if="run.startTime">
              · {{ t('groupList.runStartTime') }}: {{ run.startTime }}</template
            >
            <template v-if="run.endTime">
              · {{ t('groupList.runEndTime') }}: {{ run.endTime }}</template
            >
          </div>
          <a-alert v-if="run.errorMsg" type="error" class="run-error">{{
            run.errorMsg
          }}</a-alert>
          <div v-if="run.items?.length" class="run-items">
            <div
              v-for="(item, idx) in run.items"
              :key="idx"
              class="run-item"
              :class="{
                current: run.status === 'running' && idx === run.currentIndex,
              }"
            >
              <span class="run-item-index">{{ idx + 1 }}</span>
              <div class="run-item-main">
                <div class="run-item-name">
                  {{ item.serviceName }}
                  <span class="run-item-server">{{ item.serverName }}</span>
                  <a-tag
                    v-if="run.status === 'running' && idx === run.currentIndex"
                    size="small"
                    color="arcoblue"
                  >
                    {{ t('groupList.currentStep') }}
                  </a-tag>
                  <a-tag
                    v-else-if="
                      run.status === 'running' && idx > run.currentIndex
                    "
                    size="small"
                    color="gray"
                  >
                    {{ t('groupList.pendingStep') }}
                  </a-tag>
                </div>
                <div v-if="item.taskError" class="run-item-error">{{
                  item.taskError
                }}</div>
              </div>
              <StatusTag kind="task" :value="item.taskStatus" />
              <a-button
                v-if="
                  has(['group:publish']) &&
                  run.status === 'failed' &&
                  (item.taskStatus === 'failed' ||
                    item.taskStatus === 'canceled')
                "
                size="mini"
                type="text"
                status="warning"
                :loading="rerunningKeys.has(`${String(run.id)}:${idx}`)"
                @click="onRerunItem(run, idx)"
              >
                {{ t('groupList.rerun') }}
              </a-button>
            </div>
          </div>
          <div v-else class="run-no-items">{{ t('groupList.runNoItems') }}</div>
        </div>
        <EmptyState
          v-if="!runsLoading && runs.length === 0"
          :description="t('groupList.emptyTitle')"
        />
      </a-spin>
    </a-drawer>
  </div>
</template>

<script lang="ts" setup>
  import { computed, onUnmounted, ref } from 'vue';
  import { GROUP_RUNS_POLL_INTERVAL_MS } from '@/constants';
  import { usePolling } from '@/hooks/use-polling';
  import usePermission from '@/hooks/permission';
  import { useI18n } from 'vue-i18n';
  import { Message, Modal } from '@arco-design/web-vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import StatusTag from '@/components/status-tag/index.vue';
  import { confirmByInput } from '@/utils/confirm-input';
  import { JenkinsBizCode } from '@/utils/http/types';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import { isTargetServer, pageServers, type ServerItem } from '@/api/server';
  import type { Id } from '@/api/id';
  import {
    listGroups,
    saveGroup,
    deleteGroup,
    publishGroup,
    listGroupRuns,
    rerunGroupItem,
    type GroupInfo,
    type GroupRun,
  } from '@/api/group';

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const groups = ref<GroupInfo[]>([]);
  const services = ref<ServiceItem[]>([]);
  const servers = ref<ServerItem[]>([]);

  /** 发布项的部署目标候选：与服务器用途口径统一走 api/server（仅构建的机器不能收发布） */
  const deployableServers = computed(() =>
    servers.value.filter(isTargetServer)
  );

  const serviceNameOf = (serviceId: Id) => {
    const svc = services.value.find(
      (item) => String(item.id) === String(serviceId)
    );
    return svc ? svc.displayName || svc.name : `#${serviceId}`;
  };

  const load = async () => {
    loading.value = true;
    try {
      const { data } = await listGroups();
      groups.value = data || [];
    } finally {
      loading.value = false;
    }
  };

  /** 加载服务与服务器下拉数据（幂等，供编辑弹窗与表格展示使用） */
  const loadOptions = async () => {
    try {
      const [svcRes, srvRes] = await Promise.all([
        listEnabledServices(),
        pageServers({ pageNum: 1, pageSize: 200 }),
      ]);
      services.value = svcRes.data || [];
      servers.value = srvRes.data?.list || [];
    } catch {
      // 请求层已统一提示
    }
  };

  // ---------- 新建 / 编辑 ----------
  const editVisible = ref(false);
  const submitting = ref(false);
  const form = ref<{
    id?: Id;
    name: string;
    remark: string;
    status: number;
    failPolicy: 'abort' | 'continue';
    items: { serviceId?: Id; serverId?: Id; tag: string }[];
  }>({ name: '', remark: '', status: 1, failPolicy: 'abort', items: [] });

  const openCreate = () => {
    form.value = {
      name: '',
      remark: '',
      status: 1,
      failPolicy: 'abort',
      items: [],
    };
    editVisible.value = true;
  };

  const openEdit = (record: GroupInfo) => {
    form.value = {
      id: record.id,
      name: record.name,
      remark: record.remark || '',
      status: record.status,
      failPolicy: record.failPolicy === 'continue' ? 'continue' : 'abort',
      items: (record.items || []).map((item) => ({
        serviceId: item.serviceId,
        serverId: item.serverId,
        tag: item.tag || '',
      })),
    };
    editVisible.value = true;
  };

  const addItem = () => {
    form.value.items.push({
      serviceId: undefined,
      serverId: undefined,
      tag: '',
    });
  };

  const removeItem = (idx: number) => {
    form.value.items.splice(idx, 1);
  };

  const moveItem = (idx: number, offset: -1 | 1) => {
    const target = idx + offset;
    if (target < 0 || target >= form.value.items.length) {
      return;
    }
    const items = form.value.items;
    [items[idx], items[target]] = [items[target], items[idx]];
  };

  /** 选择服务后：服务器与 tag 默认取服务配置，减少逐项手填 */
  const onItemServiceChange = (
    item: { serviceId?: Id; serverId?: Id; tag: string },
    value: Id | undefined
  ) => {
    const svc = services.value.find((s) => String(s.id) === String(value));
    item.serverId = svc?.defaultServerId ?? undefined;
    item.tag = svc?.defaultTag || '';
  };

  /** 提交保存；失败返回 false 保持弹窗打开 */
  const submitEdit = async (): Promise<boolean> => {
    const name = form.value.name.trim();
    if (!name) {
      Message.warning(t('groupList.formNameRequired'));
      return false;
    }
    if (form.value.items.some((item) => !item.serviceId)) {
      Message.warning(t('groupList.itemRequired'));
      return false;
    }
    submitting.value = true;
    try {
      await saveGroup({
        id: form.value.id,
        name,
        remark: form.value.remark.trim() || undefined,
        status: form.value.status,
        failPolicy: form.value.failPolicy,
        items: form.value.items.map((item) => ({
          serviceId: item.serviceId as Id,
          serverId: item.serverId || null,
          tag: item.tag.trim() || null,
        })),
      });
      Message.success(t('groupList.saved'));
      await load();
      return true;
    } catch {
      return false;
    } finally {
      submitting.value = false;
    }
  };

  // ---------- 发布记录 ----------
  const runsVisible = ref(false);
  const runsLoading = ref(false);
  const runs = ref<GroupRun[]>([]);
  const runsGroupId = ref<Id | undefined>(undefined);
  const runsTitle = computed(() =>
    runsGroupId.value
      ? t('groupList.runsFor', {
          name:
            groups.value.find(
              (grp) => String(grp.id) === String(runsGroupId.value)
            )?.name || '',
        })
      : t('groupList.runsTitle')
  );

  /** 运行状态文案，色板随 StatusTag task 体系对齐部署页（running 蓝/success 绿/failed 红/canceled 灰） */
  const runStatusLabel = (status: string) => {
    if (status === 'running') {
      return t('groupList.runStatusRunning');
    }
    if (status === 'success') {
      return t('groupList.runStatusSuccess');
    }
    if (status === 'canceled') {
      return t('deployList.statusCanceled');
    }
    return t('groupList.runStatusFailed');
  };

  const reloadRuns = async () => {
    runsLoading.value = true;
    try {
      const { data } = await listGroupRuns(
        runsGroupId.value ? { groupId: runsGroupId.value } : undefined
      );
      runs.value = data || [];
    } finally {
      runsLoading.value = false;
    }
  };

  // 发布中记录每 5 秒轮询刷新（与后端推进间隔一致），终态/关抽屉后停止；
  // 页面隐藏暂停与卸载清理由 usePolling 统一处理
  const runsPolling = usePolling(
    () => {
      if (
        !runsVisible.value ||
        !runs.value.some((run) => run.status === 'running')
      ) {
        runsPolling.stop();
        return;
      }
      reloadRuns().catch(() => {
        // 请求层已统一提示
      });
    },
    { intervalMs: GROUP_RUNS_POLL_INTERVAL_MS }
  );

  const stopRunsPolling = () => runsPolling.stop();

  const startRunsPolling = () => runsPolling.start();

  const openRuns = (groupId?: Id) => {
    runsGroupId.value = groupId || 0;
    runsVisible.value = true;
    reloadRuns();
    startRunsPolling();
  };

  // ---------- 失败服务重跑 ----------
  const rerunningKeys = ref<Set<string>>(new Set());

  /** 对发布记录中失败/已取消的服务单独重跑（重建部署任务） */
  const onRerunItem = async (run: GroupRun, index: number) => {
    const key = `${String(run.id)}:${index}`;
    // 每次重跑新建一个部署任务，连点会并发重复部署同一服务
    if (rerunningKeys.value.has(key)) {
      return;
    }
    rerunningKeys.value.add(key);
    try {
      await rerunGroupItem(run.id, index);
      Message.success(t('groupList.rerunSuccess'));
      await reloadRuns();
      startRunsPolling();
    } catch {
      // 请求层已统一提示
    } finally {
      rerunningKeys.value.delete(key);
    }
  };

  // ---------- 一键发布 ----------
  const onPublish = (record: GroupInfo) => {
    if (!record.items?.length) {
      return;
    }
    Modal.confirm({
      title: t('groupList.publishTitle'),
      content: t('groupList.publishContent', {
        count: record.items.length,
        services: record.items
          .map((item) => serviceNameOf(item.serviceId))
          .join(' → '),
      }),
      okButtonProps: { status: 'warning' },
      hideCancel: false,
      onOk: async () => {
        try {
          await publishGroup(record.id);
          Message.success(t('groupList.publishStarted'));
          openRuns(record.id);
        } catch (e: unknown) {
          // 并发发布冲突按后端错误码（51101）判定，不再匹配中文原文（文案可改、码稳定）
          const code = (e as { code?: string })?.code;
          if (code === JenkinsBizCode.DEPLOY_CONFLICT) {
            Message.warning(t('groupList.publishRunning'));
          }
          throw e;
        }
      },
    });
  };

  // ---------- 删除 ----------
  /** 删除前输入编排组名称二次确认 */
  const onConfirmDelete = async (record: GroupInfo) => {
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content: t('groupList.deleteConfirm'),
      keyword: record.name,
    });
    if (!ok) {
      return;
    }
    try {
      await deleteGroup(record.id);
      Message.success(t('groupList.deleted'));
      await load();
    } catch {
      // 请求层已统一提示（如发布中不可删除）
    }
  };

  onUnmounted(stopRunsPolling);

  loadOptions();
  load();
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

  .item-tags {
    display: flex;
    flex-wrap: wrap;
    gap: 4px;
  }

  .items-empty {
    color: var(--color-text-4);
  }

  .item-list {
    display: flex;
    flex-direction: column;
    gap: 8px;

    .item-row {
      display: flex;
      gap: 8px;
      align-items: center;
    }

    .item-index {
      flex-shrink: 0;
      width: 20px;
      color: var(--color-text-3);
      text-align: center;
      font-variant-numeric: tabular-nums;
    }

    .item-select.service {
      flex: 1.2;
      min-width: 0;
    }

    .item-select.server {
      flex: 1;
      min-width: 0;
    }

    .item-tag {
      flex: 0.8;
      min-width: 0;
    }
  }

  .runs-filter {
    width: 240px;
    margin-bottom: 12px;
  }

  .runs-body {
    display: block;
    width: 100%;
  }

  .run-card {
    margin-bottom: 12px;
    padding: 12px 16px;
    background-color: var(--color-bg-2);
    border: 1px solid var(--color-border-2);
    border-radius: 6px;

    .run-head {
      display: flex;
      gap: 8px;
      align-items: center;
    }

    .run-name {
      font-weight: 600;
    }

    .run-meta {
      margin-top: 6px;
      color: var(--color-text-3);
      font-size: 12px;
    }

    .run-error {
      margin-top: 8px;
    }

    .run-items {
      margin-top: 10px;
    }

    .run-item {
      display: flex;
      gap: 10px;
      align-items: center;
      padding: 8px 10px;

      & + .run-item {
        border-top: 1px dashed var(--color-border-1);
      }

      &.current {
        background-color: var(--color-fill-2);
        border-radius: 4px;
      }

      .run-item-index {
        flex-shrink: 0;
        width: 20px;
        color: var(--color-text-3);
        text-align: center;
        font-variant-numeric: tabular-nums;
      }

      .run-item-main {
        flex: 1;
        min-width: 0;
      }

      .run-item-name {
        display: flex;
        gap: 6px;
        align-items: center;
        font-size: 13px;
      }

      .run-item-server {
        color: var(--color-text-3);
        font-size: 12px;
      }

      .run-item-error {
        margin-top: 2px;
        color: rgb(var(--red-6));
        font-size: 12px;
        word-break: break-all;
      }
    }

    .run-no-items {
      margin-top: 8px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }
</style>
