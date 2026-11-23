<template>
  <div class="container">
    <a-card :bordered="false" class="general-card">
      <template #title>
        <div class="page-header">
          <span class="page-title">{{ t('envList.title') }}</span>
        </div>
      </template>
      <template #extra>
        <a-space>
          <a-button @click="openTopo">
            <template #icon><icon-apps /></template>
            {{ t('envList.topoButton') }}
          </a-button>
          <a-button @click="openChain">
            <template #icon><icon-share-alt /></template>
            {{ t('envList.chainTitle') }}
          </a-button>
          <a-button v-if="has(['env:edit'])" type="primary" @click="openCreate">
            <template #icon><icon-plus /></template>
            {{ t('envList.create') }}
          </a-button>
        </a-space>
      </template>
      <div class="page-desc">{{ t('envList.description') }}</div>

      <a-table
        :data="envs"
        :loading="loading"
        :pagination="false"
        :bordered="{ cell: true }"
        row-key="id"
        size="medium"
      >
        <template #columns>
          <a-table-column :title="t('envList.colCode')" :width="120">
            <template #cell="{ record }">
              <a-tag size="small" color="arcoblue">{{ record.code }}</a-tag>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('envList.colName')"
            data-index="name"
            :width="140"
            ellipsis
            tooltip
          />
          <a-table-column :title="t('envList.colPromote')" :width="150">
            <template #cell="{ record }">
              <span v-if="record.promoteFrom">{{
                t('envList.promoteFrom', {
                  name: record.promoteFromName || record.promoteFrom,
                })
              }}</span>
              <span v-else class="text-muted">{{
                t('envList.promoteDirect')
              }}</span>
            </template>
          </a-table-column>
          <a-table-column :title="t('envList.colApproval')" :width="90">
            <template #cell="{ record }">
              <a-tag
                v-if="record.requireApproval === 1"
                size="small"
                color="orange"
                >{{ t('envList.approvalOn') }}</a-tag
              >
              <span v-else class="text-muted">-</span>
            </template>
          </a-table-column>
          <a-table-column :title="t('envList.colWindow')" :width="200">
            <template #cell="{ record }">
              <template v-if="record.windowEnabled === 1">
                {{ shortTime(record.windowStart) }} -
                {{ shortTime(record.windowEnd) }}
                <span v-if="record.windowDays" class="text-muted"
                  >（{{ daysLabel(record.windowDays) }}）</span
                >
              </template>
              <span v-else class="text-muted">-</span>
            </template>
          </a-table-column>
          <a-table-column :title="t('envList.colFrozen')" :width="160">
            <template #cell="{ record }">
              <a-tooltip
                v-if="record.frozen === 1"
                :content="
                  record.frozenReason || t('envList.frozenDefaultReason')
                "
              >
                <a-tag size="small" color="red"
                  ><icon-lock /> {{ t('envList.frozen') }}</a-tag
                >
              </a-tooltip>
              <span v-else class="text-muted">-</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('envList.colSort')"
            :width="80"
            align="center"
          >
            <template #cell="{ record }">{{ record.sortOrder }}</template>
          </a-table-column>
          <a-table-column :title="t('common.operation')" :width="140">
            <template #cell="{ record }">
              <a-space>
                <a-button
                  v-if="has(['env:edit'])"
                  size="mini"
                  type="text"
                  @click="openEdit(record)"
                  >{{ t('envList.edit') }}</a-button
                >
                <a-button
                  v-if="has(['env:delete'])"
                  size="mini"
                  type="text"
                  status="danger"
                  @click="onConfirmDelete(record)"
                >
                  {{ t('envList.delete') }}
                </a-button>
              </a-space>
            </template>
          </a-table-column>
        </template>
        <!-- 空状态放表格内：表格自带的「暂无数据」与卡片下方的空状态会叠成两层 -->
        <template #empty>
          <EmptyState size="small" :description="t('envList.emptyDesc')" />
        </template>
      </a-table>
    </a-card>

    <!-- 新建 / 编辑环境 -->
    <a-modal
      v-model:visible="editVisible"
      :title="form.id ? t('envList.editTitle') : t('envList.createTitle')"
      :on-before-ok="submitEdit"
      :ok-loading="submitting"
      :ok-text="t('layout.confirm')"
      :cancel-text="t('layout.cancel')"
      :width="600"
      unmount-on-close
    >
      <a-form :model="{}" layout="vertical">
        <a-row :gutter="16">
          <a-col :span="8">
            <a-form-item :label="t('envList.formCode')" required>
              <a-input
                v-model="form.code"
                :max-length="32"
                placeholder="dev / staging / prod"
                :disabled="!!form.id"
                allow-clear
              />
            </a-form-item>
          </a-col>
          <a-col :span="8">
            <a-form-item :label="t('envList.formName')" required>
              <a-input v-model="form.name" :max-length="64" allow-clear />
            </a-form-item>
          </a-col>
          <a-col :span="8">
            <a-form-item :label="t('envList.formSort')">
              <a-input-number
                v-model="form.sortOrder"
                :min="0"
                :max="999"
                style="width: 100%"
              />
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item
          :label="t('envList.formPromote')"
          :help="t('envList.formPromoteHint')"
        >
          <a-select v-model="form.promoteFrom" allow-clear>
            <a-option
              v-for="env in promotableEnvs"
              :key="env.id"
              :value="env.id"
            >
              {{ env.name }}（{{ env.code }}）
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item :label="t('envList.formApproval')">
          <a-radio-group v-model="form.requireApproval">
            <a-radio :value="0">{{ t('envList.approvalOff') }}</a-radio>
            <a-radio :value="1">{{ t('envList.approvalOn') }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item :label="t('envList.formWindow')">
          <a-radio-group v-model="form.windowEnabled">
            <a-radio :value="0">{{ t('envList.windowOff') }}</a-radio>
            <a-radio :value="1">{{ t('envList.windowOn') }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <template v-if="form.windowEnabled === 1">
          <a-row :gutter="16">
            <a-col :span="12">
              <a-form-item :label="t('envList.formWindowRange')" required>
                <a-time-picker
                  v-model="windowStart"
                  format="HH:mm"
                  style="width: 100%"
                />
              </a-form-item>
            </a-col>
            <a-col :span="12">
              <a-form-item label="~" required>
                <a-time-picker
                  v-model="windowEnd"
                  format="HH:mm"
                  style="width: 100%"
                />
              </a-form-item>
            </a-col>
          </a-row>
          <a-form-item :label="t('envList.formWindowDays')">
            <a-checkbox-group v-model="windowDays">
              <a-checkbox v-for="d in 7" :key="d" :value="d">{{
                t(`envList.day${d}`)
              }}</a-checkbox>
            </a-checkbox-group>
          </a-form-item>
        </template>
        <a-form-item :label="t('envList.formFrozen')">
          <a-radio-group v-model="form.frozen">
            <a-radio :value="0">{{ t('envList.frozenOff') }}</a-radio>
            <a-radio :value="1">{{ t('envList.frozen') }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <template v-if="form.frozen === 1">
          <a-form-item :label="t('envList.formFrozenReason')">
            <a-input
              v-model="form.frozenReason"
              :max-length="255"
              :placeholder="t('envList.formFrozenReasonPh')"
              allow-clear
            />
          </a-form-item>
          <a-form-item
            :label="t('envList.formFreezeUntil')"
            :help="t('envList.formFreezeUntilHint')"
          >
            <a-date-picker
              v-model="freezeUntil"
              show-time
              format="YYYY-MM-DD HH:mm"
              style="width: 100%"
              allow-clear
            />
          </a-form-item>
        </template>
      </a-form>
    </a-modal>

    <!-- 晋级链视图：按 promoteFrom 构成泳道流程图 -->
    <a-drawer
      v-model:visible="chainVisible"
      :title="t('envList.chainTitle')"
      :width="860"
      :footer="false"
      unmount-on-close
    >
      <a-spin :loading="chainLoading" style="width: 100%">
        <div class="page-desc">{{ t('envList.chainDesc') }}</div>
        <EmptyState
          v-if="!chainLoading && envs.length === 0"
          :description="t('envList.emptyDesc')"
        />
        <div v-else class="chain-lanes">
          <template v-for="(level, li) in chainLevels" :key="li">
            <div v-if="li > 0" class="chain-arrow">
              <icon-arrow-right />
            </div>
            <div class="chain-lane">
              <div v-for="env in level" :key="env.id" class="chain-node">
                <div class="node-head">
                  <a-tag size="small" color="arcoblue">{{ env.code }}</a-tag>
                  <span class="node-name">{{ env.name }}</span>
                </div>
                <div class="node-tags">
                  <a-tooltip
                    v-if="env.frozen === 1"
                    :content="
                      env.frozenReason || t('envList.frozenDefaultReason')
                    "
                  >
                    <a-tag size="small" color="red"
                      ><icon-lock /> {{ t('envList.frozen') }}</a-tag
                    >
                  </a-tooltip>
                  <a-tag
                    v-if="env.requireApproval === 1"
                    size="small"
                    color="orange"
                    >{{ t('envList.approvalOn') }}</a-tag
                  >
                  <a-tag
                    v-if="env.windowEnabled === 1"
                    size="small"
                    color="green"
                    >{{ t('envList.windowOn') }}</a-tag
                  >
                </div>
                <div class="node-coverage">{{
                  t('envList.chainCoverage', { count: coverageOf(env.id) })
                }}</div>
                <a-button
                  v-if="env.promoteFrom && has(['deploy:create'])"
                  size="mini"
                  type="outline"
                  long
                  class="node-promote"
                  @click="openPromote(env)"
                >
                  <template #icon><icon-swap /></template>
                  {{
                    t('envList.chainPromoteFrom', {
                      name:
                        env.promoteFromName ||
                        fromEnvOf(env)?.name ||
                        env.promoteFrom,
                    })
                  }}
                </a-button>
              </div>
            </div>
          </template>
        </div>
      </a-spin>
    </a-drawer>

    <!-- 部署拓扑：环境 → 服务器 → 服务 树（数据来自服务×环境配置） -->
    <a-drawer
      v-model:visible="topoVisible"
      :title="t('envList.topoTitle')"
      :width="720"
      :footer="false"
      unmount-on-close
    >
      <a-spin :loading="chainLoading" style="width: 100%">
        <div class="page-desc">{{ t('envList.topoDesc') }}</div>
        <EmptyState
          v-if="!chainLoading && envs.length === 0"
          :description="t('envList.emptyDesc')"
        />
        <div v-else class="topo-tree">
          <div v-for="node in topoData" :key="node.env.id" class="topo-env">
            <div class="topo-env-head">
              <a-tag size="small" color="arcoblue">{{ node.env.code }}</a-tag>
              <span class="topo-env-name">{{ node.env.name }}</span>
              <span class="text-muted">{{
                t('envList.chainCoverage', { count: node.total })
              }}</span>
            </div>
            <div v-if="!node.servers.length" class="topo-empty">{{
              t('envList.topoNoServices')
            }}</div>
            <div
              v-for="server in node.servers"
              :key="server.serverId"
              class="topo-server"
            >
              <div class="topo-server-head">
                <icon-desktop />
                <span class="topo-server-name">{{ server.serverName }}</span>
                <span class="text-muted">{{
                  t('envList.topoServiceCount', {
                    count: server.services.length,
                  })
                }}</span>
              </div>
              <div class="topo-services">
                <span
                  v-for="svc in server.services"
                  :key="svc.serviceId"
                  class="topo-service"
                >
                  {{ svc.name
                  }}<template v-if="svc.tag"
                    ><span class="topo-tag">:{{ svc.tag }}</span></template
                  >
                  <a-tag v-if="svc.profile" size="small" color="green">{{
                    svc.profile
                  }}</a-tag>
                </span>
              </div>
            </div>
          </div>
          <div
            v-if="topoUnconfigured.length"
            class="topo-env topo-unconfigured"
          >
            <div class="topo-env-head">
              <span class="topo-env-name"
                >{{ t('envList.topoUnconfigured') }}（{{
                  topoUnconfigured.length
                }}）</span
              >
            </div>
            <div class="topo-services">
              <span
                v-for="svc in topoUnconfigured"
                :key="svc.id"
                class="topo-service"
                >{{ svc.displayName || svc.name }}</span
              >
            </div>
            <div class="text-muted">{{
              t('envList.topoUnconfiguredDesc')
            }}</div>
          </div>
        </div>
      </a-spin>
    </a-drawer>

    <!-- 跨环境晋级 -->
    <a-modal
      v-model:visible="promoteVisible"
      :title="t('envList.promoteTitle')"
      :width="480"
      :on-before-ok="submitPromote"
      unmount-on-close
    >
      <a-form :model="promoteForm" layout="vertical">
        <a-form-item :label="t('envList.promotePath')">
          <a-tag color="arcoblue">{{ promoteFromName }}</a-tag>
          <icon-arrow-right />
          <a-tag color="green">{{ promoteToName }}</a-tag>
        </a-form-item>
        <a-form-item :label="t('envList.promoteService')" required>
          <a-select
            v-model="promoteForm.serviceId"
            allow-search
            :placeholder="t('envList.promoteServicePh')"
          >
            <a-option
              v-for="svc in promoteServiceOptions"
              :key="svc.id"
              :value="svc.id"
            >
              {{ svc.displayName || svc.name }}
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          :label="t('envList.promoteTag')"
          :help="t('envList.promoteTagHint')"
        >
          <a-input
            v-model="promoteForm.deployTag"
            :max-length="64"
            allow-clear
          />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script lang="ts" setup>
  import { computed, ref, reactive } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import usePermission from '@/hooks/permission';
  import EmptyState from '@/components/empty-state/index.vue';
  import { confirmByInput } from '@/utils/confirm-input';
  import {
    listEnvs,
    listServiceEnvConfig,
    saveEnv,
    deleteEnv,
    promoteDeploy,
    type EnvInfo,
    type ServiceEnvItem,
  } from '@/api/env';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import { pageServers, type ServerItem } from '@/api/server';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const envs = ref<EnvInfo[]>([]);

  const load = async () => {
    loading.value = true;
    try {
      const { data } = await listEnvs();
      envs.value = data || [];
    } finally {
      loading.value = false;
    }
  };

  const shortTime = (value: string | null) => (value ? value.slice(0, 5) : '-');

  const daysLabel = (days: string) =>
    days
      .split(',')
      .map((d) => t(`envList.day${Number(d)}`))
      .join('/');

  // ---------- 新建 / 编辑 ----------
  const editVisible = ref(false);
  const submitting = ref(false);
  const form = ref<{
    id?: Id;
    code: string;
    name: string;
    sortOrder: number;
    promoteFrom?: Id;
    requireApproval: number;
    windowEnabled: number;
    frozen: number;
    frozenReason: string;
  }>({
    code: '',
    name: '',
    sortOrder: 0,
    promoteFrom: undefined,
    requireApproval: 0,
    windowEnabled: 0,
    frozen: 0,
    frozenReason: '',
  });
  const windowStart = ref<string>('');
  const windowEnd = ref<string>('');
  const windowDays = ref<number[]>([]);
  const freezeUntil = ref<string>('');

  /** 晋级来源候选：排除自身 */
  const promotableEnvs = computed(() =>
    envs.value.filter((env) => String(env.id) !== String(form.value.id))
  );

  const openCreate = () => {
    form.value = {
      code: '',
      name: '',
      sortOrder: envs.value.length + 1,
      promoteFrom: undefined,
      requireApproval: 0,
      windowEnabled: 0,
      frozen: 0,
      frozenReason: '',
    };
    windowStart.value = '';
    windowEnd.value = '';
    windowDays.value = [];
    freezeUntil.value = '';
    editVisible.value = true;
  };

  const openEdit = (record: EnvInfo) => {
    form.value = {
      id: record.id,
      code: record.code,
      name: record.name,
      sortOrder: record.sortOrder,
      promoteFrom: record.promoteFrom ?? undefined,
      requireApproval: record.requireApproval,
      windowEnabled: record.windowEnabled,
      frozen: record.frozen,
      frozenReason: record.frozenReason || '',
    };
    windowStart.value = record.windowStart
      ? record.windowStart.slice(0, 5)
      : '';
    windowEnd.value = record.windowEnd ? record.windowEnd.slice(0, 5) : '';
    windowDays.value = (record.windowDays || '')
      .split(',')
      .map((d) => Number(d))
      .filter((d) => d >= 1 && d <= 7);
    freezeUntil.value = record.freezeUntil || '';
    editVisible.value = true;
  };

  /** 提交保存；失败返回 false 保持弹窗打开 */
  const submitEdit = async (): Promise<boolean> => {
    const code = form.value.code.trim();
    const name = form.value.name.trim();
    if (!code) {
      Message.warning(t('envList.codeRequired'));
      return false;
    }
    if (!name) {
      Message.warning(t('envList.nameRequired'));
      return false;
    }
    if (
      form.value.windowEnabled === 1 &&
      (!windowStart.value || !windowEnd.value)
    ) {
      Message.warning(t('envList.windowRangeRequired'));
      return false;
    }
    submitting.value = true;
    try {
      await saveEnv({
        id: form.value.id,
        code,
        name,
        sortOrder: form.value.sortOrder,
        promoteFrom: form.value.promoteFrom || null,
        requireApproval: form.value.requireApproval,
        windowEnabled: form.value.windowEnabled,
        windowStart:
          form.value.windowEnabled === 1 ? windowStart.value : undefined,
        windowEnd: form.value.windowEnabled === 1 ? windowEnd.value : undefined,
        windowDays:
          form.value.windowEnabled === 1 && windowDays.value.length
            ? [...windowDays.value].sort((a, b) => a - b).join(',')
            : undefined,
        frozen: form.value.frozen,
        frozenReason:
          form.value.frozen === 1
            ? form.value.frozenReason.trim() || undefined
            : undefined,
        freezeUntil:
          form.value.frozen === 1 && freezeUntil.value
            ? dayjs(freezeUntil.value).valueOf()
            : undefined,
      });
      Message.success(t('envList.saved'));
      await load();
      return true;
    } catch {
      return false;
    } finally {
      submitting.value = false;
    }
  };

  // ---------- 删除 ----------
  /** 删除前输入环境名称二次确认 */
  const onConfirmDelete = async (record: EnvInfo) => {
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content: t('envList.deleteConfirm'),
      keyword: record.name,
    });
    if (!ok) {
      return;
    }
    try {
      await deleteEnv(record.id);
      Message.success(t('envList.deleted'));
      await load();
    } catch {
      // 请求层已统一提示（被引用时后端拒绝）
    }
  };

  // ---------- 晋级链视图 ----------
  const chainVisible = ref(false);
  const chainLoading = ref(false);
  const chainServices = ref<ServiceItem[]>([]);
  /** serviceId → 已纳管的环境 ID 集合（服务×环境配置）；键值统一字符串，雪花 ID 运行时是 string */
  const serviceEnvMap = ref<Map<string, string[]>>(new Map());
  /** serviceId → 完整服务×环境配置（部署拓扑用，含部署目标服务器/Tag/Profile） */
  const serviceEnvConfigs = ref<Map<string, ServiceEnvItem[]>>(new Map());
  /** serverId → 服务器（部署拓扑展示服务器名） */
  const serverMap = ref<Map<string, ServerItem>>(new Map());

  const envById = computed(
    () => new Map(envs.value.map((env) => [String(env.id), env]))
  );
  const fromEnvOf = (env?: EnvInfo | null) =>
    env?.promoteFrom ? envById.value.get(String(env.promoteFrom)) : undefined;

  /** 每个环境的服务覆盖数 */
  const coverageOf = (envId: Id) => {
    let count = 0;
    serviceEnvMap.value.forEach((envIds) => {
      if (envIds.includes(String(envId))) {
        count += 1;
      }
    });
    return count;
  };

  /** 按 promoteFrom 分层：根环境为第 0 层，子环境依次向右（防环） */
  const chainLevels = computed<EnvInfo[][]>(() => {
    const list = envs.value;
    if (!list.length) {
      return [];
    }
    const childIds = new Set(
      list
        .filter(
          (e) => e.promoteFrom && envById.value.has(String(e.promoteFrom))
        )
        .map((e) => String(e.id))
    );
    const levels: EnvInfo[][] = [];
    let current = list.filter((e) => !childIds.has(String(e.id)));
    levels.push(current);
    for (let i = 0; i < list.length && current.length; i += 1) {
      const parentIds = new Set(current.map((e) => String(e.id)));
      current = list.filter(
        (e) =>
          childIds.has(String(e.id)) &&
          parentIds.has(String(e.promoteFrom ?? ''))
      );
      current.forEach((e) => childIds.delete(String(e.id)));
      if (current.length) {
        levels.push(current);
      }
    }
    return levels;
  });

  /** 全量拉取启用服务、服务×环境配置与服务器列表（晋级链/部署拓扑共用，首次后缓存） */
  const ensureChainData = async () => {
    if (chainServices.value.length) {
      return;
    }
    chainLoading.value = true;
    try {
      const [svcRes, serverRes] = await Promise.all([
        listEnabledServices(),
        pageServers({ pageNum: 1, pageSize: 500 }),
      ]);
      chainServices.value = svcRes.data || [];
      serverMap.value = new Map(
        (serverRes.data?.list || []).map((item) => [String(item.id), item])
      );
      const configs = await Promise.all(
        chainServices.value.map(async (svc) => {
          try {
            const { data } = await listServiceEnvConfig(svc.id);
            return { serviceId: svc.id, items: data || [] };
          } catch {
            return { serviceId: svc.id, items: [] as ServiceEnvItem[] };
          }
        })
      );
      const fullMap = new Map<string, ServiceEnvItem[]>();
      const envIdMap = new Map<string, string[]>();
      configs.forEach((item) => {
        const key = String(item.serviceId);
        fullMap.set(key, item.items);
        envIdMap.set(
          key,
          item.items.map((conf) => String(conf.envId))
        );
      });
      serviceEnvConfigs.value = fullMap;
      serviceEnvMap.value = envIdMap;
    } catch {
      // 请求层已统一提示
    } finally {
      chainLoading.value = false;
    }
  };

  // ---------- 部署拓扑 ----------
  const topoVisible = ref(false);

  /** 打开晋级链视图：数据由 ensureChainData 统一加载 */
  const openChain = async () => {
    chainVisible.value = true;
    await ensureChainData();
  };

  const openTopo = async () => {
    topoVisible.value = true;
    await ensureChainData();
  };

  /** 拓扑节点：环境 → 部署目标服务器 → 服务（含 Tag/Profile） */
  interface TopoServiceNode {
    serviceId: Id;
    name: string;
    tag: string | null;
    profile: string | null;
  }
  interface TopoServerNode {
    serverId: Id;
    serverName: string;
    services: TopoServiceNode[];
  }
  interface TopoEnvNode {
    env: EnvInfo;
    servers: TopoServerNode[];
    total: number;
  }

  const topoData = computed<TopoEnvNode[]>(() => {
    const nodes = new Map<string, TopoEnvNode>();
    envs.value.forEach((env) =>
      nodes.set(String(env.id), { env, servers: [], total: 0 })
    );
    chainServices.value.forEach((svc) => {
      (serviceEnvConfigs.value.get(String(svc.id)) || []).forEach((item) => {
        const node = nodes.get(String(item.envId));
        if (!node) {
          return;
        }
        let server = node.servers.find(
          (s) => String(s.serverId) === String(item.serverId)
        );
        if (!server) {
          server = {
            serverId: item.serverId,
            serverName:
              serverMap.value.get(String(item.serverId))?.name ||
              `#${item.serverId}`,
            services: [],
          };
          node.servers.push(server);
        }
        server.services.push({
          serviceId: svc.id,
          name: svc.displayName || svc.name,
          tag: item.tag,
          profile: item.profile,
        });
        node.total += 1;
      });
    });
    return [...nodes.values()].sort(
      (a, b) => a.env.sortOrder - b.env.sortOrder
    );
  });

  /** 已启用但未配置任何环境的服务（提示去服务编辑中补配置） */
  const topoUnconfigured = computed(() =>
    chainServices.value.filter(
      (svc) => (serviceEnvConfigs.value.get(String(svc.id)) || []).length === 0
    )
  );

  // ---------- 跨环境晋级 ----------
  const promoteVisible = ref(false);
  const promoteToEnv = ref<EnvInfo | null>(null);
  const promoteForm = reactive({
    fromEnvId: 0 as Id,
    toEnvId: 0 as Id,
    serviceId: undefined as Id | undefined,
    deployTag: '',
  });

  const promoteFromName = computed(() => {
    const from = fromEnvOf(promoteToEnv.value);
    return from ? from.name : String(promoteForm.fromEnvId || '-');
  });
  const promoteToName = computed(() => promoteToEnv.value?.name || '-');

  /** 可晋级服务：来源环境已纳管的服务 */
  const promoteServiceOptions = computed(() =>
    chainServices.value.filter((svc) =>
      (serviceEnvMap.value.get(String(svc.id)) || []).includes(
        String(promoteForm.fromEnvId)
      )
    )
  );

  const openPromote = (env: EnvInfo) => {
    promoteToEnv.value = env;
    promoteForm.fromEnvId = env.promoteFrom || 0;
    promoteForm.toEnvId = env.id;
    promoteForm.serviceId = undefined;
    promoteForm.deployTag = '';
    promoteVisible.value = true;
  };

  const submitPromote = async (): Promise<boolean> => {
    if (!promoteForm.serviceId) {
      Message.warning(t('envList.promoteServiceRequired'));
      return false;
    }
    try {
      await promoteDeploy({
        serviceId: promoteForm.serviceId,
        fromEnvId: promoteForm.fromEnvId,
        toEnvId: promoteForm.toEnvId,
        deployTag: promoteForm.deployTag.trim() || undefined,
      });
      Message.success(t('envList.promoteSuccess'));
      return true;
    } catch {
      return false;
    }
  };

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

  .text-muted {
    color: var(--color-text-3);
    font-size: 12px;
  }

  // 晋级链泳道：横向分列，列内节点竖排，列间箭头
  .chain-lanes {
    display: flex;
    gap: 8px;
    align-items: stretch;
    padding: 8px 2px 16px;
    overflow-x: auto;

    .chain-arrow {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      justify-content: center;
      color: var(--color-text-3);
      font-size: 18px;
    }

    .chain-lane {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: 12px;
      min-width: 200px;
    }

    .chain-node {
      display: flex;
      flex-direction: column;
      gap: 8px;
      padding: 12px 14px;
      background-color: var(--color-bg-2);
      border: 1px solid var(--color-border-2);
      border-radius: 8px;

      .node-head {
        display: flex;
        gap: 6px;
        align-items: center;
      }

      .node-name {
        font-weight: 600;
      }

      .node-tags {
        display: flex;
        flex-wrap: wrap;
        gap: 4px;
        min-height: 22px;
      }

      .node-coverage {
        color: var(--color-text-3);
        font-size: 12px;
      }

      .node-promote {
        flex-shrink: 0;
      }
    }
  }

  // 部署拓扑：环境卡片 → 服务器行 → 服务标签流
  .topo-tree {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .topo-env {
    padding: 12px 14px;
    background-color: var(--color-bg-2);
    border: 1px solid var(--color-border-2);
    border-radius: 8px;

    .topo-env-head {
      display: flex;
      gap: 8px;
      align-items: center;
      margin-bottom: 8px;
    }

    .topo-env-name {
      font-weight: 600;
    }

    .topo-empty {
      padding: 8px 0;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .topo-server {
    padding: 8px 10px;
    border: 1px dashed var(--color-border-2);
    border-radius: 6px;

    & + .topo-server {
      margin-top: 8px;
    }

    .topo-server-head {
      display: flex;
      gap: 6px;
      align-items: center;
      margin-bottom: 6px;
      color: var(--color-text-2);
      font-size: 13px;
    }

    .topo-server-name {
      font-weight: 500;
    }
  }

  .topo-services {
    display: flex;
    flex-wrap: wrap;
    gap: 6px 12px;
  }

  .topo-service {
    display: inline-flex;
    gap: 4px;
    align-items: center;
    padding: 2px 8px;
    font-size: 12px;
    background-color: var(--color-fill-1);
    border-radius: 4px;

    .topo-tag {
      color: var(--color-text-3);
    }
  }

  .topo-unconfigured {
    border-style: dashed;
  }
</style>
