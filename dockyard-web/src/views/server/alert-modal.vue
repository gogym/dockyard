<template>
  <a-modal
    :visible="visible"
    :title="t('serverList.alertTitle')"
    :width="900"
    :footer="false"
    unmount-on-close
    @cancel="emit('update:visible', false)"
    @close="emit('update:visible', false)"
  >
    <a-tabs v-model:active-key="activeTab" @change="onTabChange">
      <!-- 规则管理 -->
      <a-tab-pane key="rules" :title="t('serverList.alertTabRules')">
        <div class="alert-toolbar">
          <a-button
            v-permission="['monitor:edit']"
            type="primary"
            size="small"
            status="success"
            @click="openRuleForm()"
          >
            <template #icon><icon-plus /></template>
            {{ t('serverList.alertAddRule') }}
          </a-button>
          <a-button size="small" @click="loadRules">
            <template #icon><icon-refresh /></template>
            {{ t('serverList.alertRefresh') }}
          </a-button>
        </div>
        <a-table
          :data="rules"
          :loading="rulesLoading"
          :pagination="false"
          :scroll="{ x: 820 }"
        >
          <template #columns>
            <a-table-column
              :title="t('serverList.alertColServer')"
              :width="140"
            >
              <template #cell="{ record }">
                <a-tag v-if="record.serverId === 0" color="gray">{{
                  t('serverList.alertAllServers')
                }}</a-tag>
                <span v-else>{{ record.serverName || record.serverId }}</span>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColMetric')"
              :width="110"
            >
              <template #cell="{ record }">
                <a-tag :color="metricColor(record.metric)">{{
                  metricLabel(record.metric)
                }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColCondition')"
              :width="150"
            >
              <template #cell="{ record }">
                {{ record.comparator === 'lt' ? '<' : '>' }}
                {{ record.threshold }}%
              </template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColCooldown')"
              :width="100"
              align="center"
            >
              <template #cell="{ record }"
                >{{ record.cooldownMinutes }}min</template
              >
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColEnabled')"
              :width="90"
              align="center"
            >
              <template #cell="{ record }">
                <a-tag v-if="record.enabled === 1" color="green">{{
                  t('serverList.alertEnabled')
                }}</a-tag>
                <a-tag v-else color="gray">{{
                  t('serverList.alertDisabled')
                }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColAction')"
              :width="130"
              align="center"
            >
              <template #cell="{ record }">
                <a-button
                  v-if="has(['monitor:edit'])"
                  size="mini"
                  type="text"
                  @click="openRuleForm(record)"
                >
                  {{ t('serverList.alertEdit') }}
                </a-button>
                <a-popconfirm
                  v-if="has(['monitor:edit'])"
                  :content="t('serverList.alertDeleteConfirm')"
                  @ok="onDeleteRule(record)"
                >
                  <a-button size="mini" type="text" status="danger">
                    {{ t('serverList.alertDelete') }}
                  </a-button>
                </a-popconfirm>
              </template>
            </a-table-column>
          </template>
          <template #empty>
            <EmptyState
              size="small"
              :title="t('serverList.alertEmptyTitle')"
              :description="t('serverList.alertEmptyDesc')"
            />
          </template>
        </a-table>
      </a-tab-pane>

      <!-- 告警记录 -->
      <a-tab-pane key="logs" :title="t('serverList.alertTabLogs')">
        <div class="alert-toolbar">
          <a-select
            v-model="logServerId"
            allow-clear
            size="small"
            style="width: 200px"
            :placeholder="t('serverList.alertLogServerPlaceholder')"
            @change="loadLogs"
          >
            <a-option v-for="s in servers" :key="s.id" :value="s.id">{{
              s.name
            }}</a-option>
          </a-select>
          <a-button size="small" @click="loadLogs">
            <template #icon><icon-refresh /></template>
            {{ t('serverList.alertRefresh') }}
          </a-button>
        </div>
        <a-table
          :data="logs"
          :loading="logsLoading"
          :pagination="false"
          :scroll="{ x: 820 }"
        >
          <template #columns>
            <a-table-column :title="t('serverList.alertColTime')" :width="160">
              <template #cell="{ record }">{{
                record.createdAt || record.checkedAt
              }}</template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColServer')"
              :width="140"
            >
              <template #cell="{ record }">{{
                record.serverName || record.serverId
              }}</template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColMessage')"
              :min-width="260"
              ellipsis
              tooltip
            >
              <template #cell="{ record }">{{ record.message }}</template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.alertColNotified')"
              :width="100"
              align="center"
            >
              <template #cell="{ record }">
                <a-tag v-if="record.notified === 1" color="green">{{
                  t('serverList.alertNotifiedYes')
                }}</a-tag>
                <a-tag v-else color="gray">{{
                  t('serverList.alertNotifiedNo')
                }}</a-tag>
              </template>
            </a-table-column>
          </template>
          <template #empty>
            <EmptyState
              size="small"
              :title="t('serverList.alertLogEmptyTitle')"
              :description="t('serverList.alertLogEmptyDesc')"
            />
          </template>
        </a-table>
      </a-tab-pane>
    </a-tabs>

    <!-- 规则编辑弹窗 -->
    <a-modal
      v-model:visible="ruleFormVisible"
      :title="
        ruleForm.id
          ? t('serverList.alertEditTitle')
          : t('serverList.alertAddTitle')
      "
      :width="480"
      unmount-on-close
      @before-ok="onSaveRule"
    >
      <a-form :model="ruleForm" layout="vertical">
        <a-form-item :label="t('serverList.alertColServer')">
          <a-select v-model="ruleForm.serverId">
            <a-option :value="0">{{
              t('serverList.alertAllServers')
            }}</a-option>
            <a-option v-for="s in servers" :key="s.id" :value="s.id">{{
              s.name
            }}</a-option>
          </a-select>
        </a-form-item>
        <a-form-item :label="t('serverList.alertColMetric')">
          <a-select v-model="ruleForm.metric">
            <a-option value="cpu">{{
              t('serverList.alertMetricCpu')
            }}</a-option>
            <a-option value="mem">{{
              t('serverList.alertMetricMem')
            }}</a-option>
            <a-option value="disk">{{
              t('serverList.alertMetricDisk')
            }}</a-option>
            <a-option value="load">{{
              t('serverList.alertMetricLoad')
            }}</a-option>
          </a-select>
        </a-form-item>
        <a-form-item :label="t('serverList.alertCondition')">
          <a-space>
            <a-select v-model="ruleForm.comparator" style="width: 120px">
              <a-option value="gt">{{ t('serverList.alertCmpGt') }}</a-option>
              <a-option value="lt">{{ t('serverList.alertCmpLt') }}</a-option>
            </a-select>
            <a-input-number
              v-model="ruleForm.threshold"
              :min="0"
              :max="100"
              style="width: 120px"
            />
            <span>{{ ruleForm.metric === 'load' ? '' : '%' }}</span>
          </a-space>
        </a-form-item>
        <a-form-item
          :label="t('serverList.alertCooldownLabel')"
          :help="t('serverList.alertCooldownHint')"
        >
          <a-input-number
            v-model="ruleForm.cooldownMinutes"
            :min="1"
            :max="1440"
            style="width: 160px"
          />
        </a-form-item>
        <!-- 告警通知统一走全局渠道：推送到 系统管理-通知渠道 中开启“接收告警”的启用渠道 -->
        <a-alert type="info" class="alert-notify-hint">{{
          t('serverList.alertNotifyGlobalHint')
        }}</a-alert>
        <a-form-item :label="t('serverList.alertColEnabled')">
          <a-switch v-model="ruleForm.enabled" />
        </a-form-item>
      </a-form>
    </a-modal>
  </a-modal>
</template>

<script setup lang="ts">
  import { ref, reactive } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import usePermission from '@/hooks/permission';
  import EmptyState from '@/components/empty-state/index.vue';
  import {
    listAlertRules,
    saveAlertRule,
    deleteAlertRule,
    listAlertLogs,
    type AlertRule,
    type AlertLog,
  } from '@/api/alert';
  import type { ServerItem } from '@/api/server';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const { has } = usePermission();

  defineProps<{ visible: boolean; servers: ServerItem[] }>();
  const emit = defineEmits<{ (e: 'update:visible', value: boolean): void }>();

  const activeTab = ref('rules');
  const rules = ref<AlertRule[]>([]);
  const rulesLoading = ref(false);
  const logs = ref<AlertLog[]>([]);
  const logsLoading = ref(false);
  const logServerId = ref<Id | undefined>(undefined);

  const loadRules = async () => {
    rulesLoading.value = true;
    try {
      const { data } = await listAlertRules();
      rules.value = data || [];
    } catch {
      // 请求层已统一提示
    } finally {
      rulesLoading.value = false;
    }
  };

  const loadLogs = async () => {
    logsLoading.value = true;
    try {
      const { data } = await listAlertLogs({
        serverId: logServerId.value,
        limit: 200,
      });
      logs.value = data || [];
    } catch {
      // 请求层已统一提示
    } finally {
      logsLoading.value = false;
    }
  };

  const onTabChange = (key: string | number) => {
    if (key === 'rules') {
      loadRules();
    } else {
      loadLogs();
    }
  };

  // 规则编辑表单
  const ruleFormVisible = ref(false);
  const ruleForm = reactive({
    id: undefined as Id | undefined,
    serverId: 0 as Id,
    metric: 'cpu',
    comparator: 'gt',
    threshold: 90,
    cooldownMinutes: 30,
    enabled: true,
  });

  const openRuleForm = (rule?: AlertRule) => {
    ruleForm.id = rule?.id;
    ruleForm.serverId = rule?.serverId ?? 0;
    ruleForm.metric = rule?.metric ?? 'cpu';
    ruleForm.comparator = rule?.comparator ?? 'gt';
    ruleForm.threshold = rule?.threshold ?? 90;
    ruleForm.cooldownMinutes = rule?.cooldownMinutes ?? 30;
    ruleForm.enabled = rule?.enabled !== 0;
    ruleFormVisible.value = true;
  };

  const onSaveRule = async () => {
    try {
      await saveAlertRule({
        id: ruleForm.id,
        serverId: ruleForm.serverId,
        metric: ruleForm.metric,
        comparator: ruleForm.comparator,
        threshold: ruleForm.threshold,
        cooldownMinutes: ruleForm.cooldownMinutes,
        enabled: ruleForm.enabled ? 1 : 0,
      });
      Message.success(t('serverList.alertSaveSuccess'));
      loadRules();
      return true;
    } catch {
      // 请求层已统一提示
      return false;
    }
  };

  const onDeleteRule = async (rule: AlertRule) => {
    try {
      await deleteAlertRule(rule.id);
      Message.success(t('serverList.alertDeleteSuccess'));
      loadRules();
    } catch {
      // 请求层已统一提示
    }
  };

  // 展示辅助
  const metricLabel = (metric: string) => {
    if (metric === 'mem') {
      return t('serverList.alertMetricMem');
    }
    if (metric === 'disk') {
      return t('serverList.alertMetricDisk');
    }
    if (metric === 'load') {
      return t('serverList.alertMetricLoad');
    }
    if (metric === 'patrol') {
      return t('serverList.alertMetricPatrol');
    }
    return t('serverList.alertMetricCpu');
  };
  const metricColor = (metric: string) => {
    if (metric === 'mem') {
      return 'purple';
    }
    if (metric === 'disk') {
      return 'orange';
    }
    if (metric === 'load') {
      return 'cyan';
    }
    if (metric === 'patrol') {
      return 'red';
    }
    return 'arcoblue';
  };

  defineExpose({ loadRules, loadLogs });
</script>

<style scoped lang="less">
  .alert-toolbar {
    display: flex;
    gap: 8px;
    align-items: center;
    margin-bottom: 12px;
  }

  .alert-notify-hint {
    margin-bottom: 16px;
  }
</style>
