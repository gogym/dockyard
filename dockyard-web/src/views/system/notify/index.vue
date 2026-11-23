<template>
  <div class="system-notify">
    <a-card class="general-card" :title="t('notifyChannel.title')">
      <a-alert type="info" class="desc">{{ t('notifyChannel.desc') }}</a-alert>

      <div class="filter-bar">
        <a-button
          v-permission="['notify:edit']"
          type="primary"
          status="success"
          @click="openCreate"
        >
          <template #icon><icon-plus /></template>
          {{ t('notifyChannel.create') }}
        </a-button>
        <a-button @click="loadData">
          <template #icon><icon-refresh /></template>
          {{ t('notifyChannel.refresh') }}
        </a-button>
      </div>

      <!-- 渠道列表 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="false"
        row-key="id"
      >
        <template #columns>
          <a-table-column
            :title="t('notifyChannel.colName')"
            :width="180"
            align="center"
          >
            <template #cell="{ record }">
              <span>{{ record.name }}</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('notifyChannel.colType')"
            :width="120"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag size="small">{{
                t(`notifyChannel.type.${record.type}`)
              }}</a-tag>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('notifyChannel.colReceiveAlert')"
            :width="110"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag
                v-if="record.receiveAlert === 1"
                size="small"
                color="orangered"
              >
                {{ t('notifyChannel.receiveAlertYes') }}
              </a-tag>
              <span v-else>-</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('notifyChannel.colStatus')"
            :width="100"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('notifyChannel.statusEnabled')"
                :label-off="t('notifyChannel.statusDisabled')"
              />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('notifyChannel.colRemark')"
            data-index="remark"
            ellipsis
            tooltip
            align="center"
          />
          <a-table-column
            :title="t('notifyChannel.colUpdatedAt')"
            :width="180"
            align="center"
          >
            <template #cell="{ record }">{{
              formatDateTime(record.updatedAt)
            }}</template>
          </a-table-column>
          <a-table-column
            :title="t('notifyChannel.colOperation')"
            :width="200"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <a-button
                v-if="has(['notify:edit'])"
                size="mini"
                type="text"
                :loading="testingId === record.id"
                @click="onTestSaved(record)"
              >
                {{ t('notifyChannel.test') }}
              </a-button>
              <a-button
                v-if="has(['notify:edit'])"
                size="mini"
                type="text"
                @click="openEdit(record)"
              >
                {{ t('notifyChannel.edit') }}
              </a-button>
              <a-popconfirm
                :content="t('notifyChannel.deleteConfirm')"
                @ok="onDelete(record)"
              >
                <a-button
                  v-if="has(['notify:edit'])"
                  size="mini"
                  type="text"
                  status="danger"
                >
                  {{ t('notifyChannel.delete') }}
                </a-button>
              </a-popconfirm>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('notifyChannel.emptyTitle')"
            :description="t('notifyChannel.emptyDesc')"
          >
            <a-button
              v-if="has(['notify:edit'])"
              type="primary"
              size="small"
              @click="openCreate"
            >
              {{ t('notifyChannel.create') }}
            </a-button>
          </EmptyState>
        </template>
      </a-table>
    </a-card>

    <!-- 新增/编辑抽屉 -->
    <a-drawer
      v-model:visible="drawerVisible"
      :title="
        isEdit ? t('notifyChannel.editTitle') : t('notifyChannel.createTitle')
      "
      :width="560"
      unmount-on-close
    >
      <a-form ref="formRef" :model="form" layout="vertical">
        <a-form-item
          field="name"
          :label="t('notifyChannel.name')"
          :rules="[
            { required: true, message: t('notifyChannel.nameRequired') },
          ]"
          :help="t('notifyChannel.nameHint')"
        >
          <a-input
            v-model="form.name"
            :max-length="64"
            placeholder="ops-group"
          />
        </a-form-item>
        <a-form-item
          field="type"
          :label="t('notifyChannel.typeLabel')"
          :rules="[
            { required: true, message: t('notifyChannel.typeRequired') },
          ]"
        >
          <a-select
            v-model="form.type"
            allow-clear
            :placeholder="t('notifyChannel.typePlaceholder')"
          >
            <a-option value="dingtalk">{{
              t('notifyChannel.type.dingtalk')
            }}</a-option>
            <a-option value="wecom">{{
              t('notifyChannel.type.wecom')
            }}</a-option>
            <a-option value="feishu">{{
              t('notifyChannel.type.feishu')
            }}</a-option>
            <a-option value="slack">{{
              t('notifyChannel.type.slack')
            }}</a-option>
            <a-option value="email">{{
              t('notifyChannel.type.email')
            }}</a-option>
            <a-option value="webhook">{{
              t('notifyChannel.type.webhook')
            }}</a-option>
          </a-select>
        </a-form-item>

        <!-- webhook 类渠道参数 -->
        <template v-if="isWebhookChannel">
          <a-form-item
            field="webhook"
            :label="t('notifyChannel.configWebhook')"
            required
          >
            <a-input
              v-model="state.webhook"
              :max-length="512"
              placeholder="https://oapi.dingtalk.com/robot/send?access_token=..."
            />
          </a-form-item>
          <a-form-item
            v-if="supportSecret"
            field="secret"
            :label="t('notifyChannel.configSecret')"
            :help="t('notifyChannel.configSecretHint')"
          >
            <a-input
              v-model="state.secret"
              :max-length="256"
              allow-clear
              placeholder="SEC..."
            />
          </a-form-item>
        </template>

        <!-- 邮件渠道参数 -->
        <template v-if="form.type === 'email'">
          <a-row :gutter="12">
            <a-col :span="16">
              <a-form-item
                field="host"
                :label="t('notifyChannel.configHost')"
                required
              >
                <a-input
                  v-model="state.host"
                  placeholder="smtp.exmail.qq.com"
                />
              </a-form-item>
            </a-col>
            <a-col :span="8">
              <a-form-item field="port" :label="t('notifyChannel.configPort')">
                <a-input v-model="state.port" placeholder="465" />
              </a-form-item>
            </a-col>
          </a-row>
          <a-form-item
            field="username"
            :label="t('notifyChannel.configUsername')"
            required
          >
            <a-input
              v-model="state.username"
              placeholder="noreply@company.com"
            />
          </a-form-item>
          <a-form-item
            field="password"
            :label="t('notifyChannel.configPassword')"
          >
            <a-input-password v-model="state.password" allow-clear />
          </a-form-item>
          <a-form-item field="from" :label="t('notifyChannel.configFrom')">
            <a-input
              v-model="state.from"
              :placeholder="t('notifyChannel.configFromPlaceholder')"
            />
          </a-form-item>
          <a-form-item
            field="to"
            :label="t('notifyChannel.configTo')"
            required
            :help="t('notifyChannel.configToHint')"
          >
            <a-input v-model="state.to" placeholder="a@x.com,b@y.com" />
          </a-form-item>
          <a-form-item
            field="subject"
            :label="t('notifyChannel.configSubject')"
          >
            <a-input
              v-model="state.subject"
              :placeholder="t('notifyChannel.configSubjectPlaceholder')"
            />
          </a-form-item>
          <a-form-item
            field="ssl"
            :label="t('notifyChannel.configSsl')"
            :help="t('notifyChannel.configSslHint')"
          >
            <a-switch v-model="state.ssl" />
          </a-form-item>
        </template>

        <a-form-item
          field="receiveAlertEnabled"
          :label="t('notifyChannel.receiveAlert')"
          :help="t('notifyChannel.receiveAlertHint')"
        >
          <a-switch v-model="form.receiveAlertEnabled" />
        </a-form-item>
        <a-form-item field="statusEnabled" :label="t('notifyChannel.status')">
          <a-switch v-model="form.statusEnabled" />
        </a-form-item>

        <!-- 部署通知消息模板 -->
        <a-form-item
          field="template"
          :label="t('notifyChannel.template')"
          :help="t('notifyChannel.templateHint')"
        >
          <a-textarea
            v-model="form.template"
            :max-length="2000"
            :auto-size="{ minRows: 3, maxRows: 8 }"
            :placeholder="templatePlaceholder"
          />
        </a-form-item>
        <a-form-item field="remark" :label="t('notifyChannel.remark')">
          <a-textarea
            v-model="form.remark"
            :max-length="255"
            :auto-size="{ minRows: 2, maxRows: 4 }"
          />
        </a-form-item>

        <!-- 发送测试 -->
        <a-form-item :label="t('notifyChannel.test')">
          <a-button :loading="testing" :disabled="!canTest" @click="onTest">
            {{ t('notifyChannel.testBtn') }}
          </a-button>
        </a-form-item>
      </a-form>
      <template #footer>
        <a-space>
          <a-button @click="drawerVisible = false">{{
            t('notifyChannel.cancel')
          }}</a-button>
          <a-button type="primary" :loading="saving" @click="onSave">{{
            t('notifyChannel.save')
          }}</a-button>
        </a-space>
      </template>
    </a-drawer>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import { formatDateTime } from '@/utils';
  import usePermission from '@/hooks/permission';
  import {
    listNotifyChannels,
    saveNotifyChannel,
    deleteNotifyChannel,
    testGlobalNotifyChannel,
    type NotifyChannelItem,
  } from '@/api/notify';
  import {
    applyNotifyConfig,
    buildNotifyConfig,
    supportSecretOf,
    WEBHOOK_CHANNELS,
    type NotifyConfigState,
  } from '@/views/service/composables/use-notify-config';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const { has } = usePermission();

  const loading = ref(false);
  const saving = ref(false);
  const testing = ref(false);
  const testingId = ref<Id | null>(null);
  const drawerVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  const tableData = ref<NotifyChannelItem[]>([]);
  const formRef = ref();

  const defaultState = (): NotifyConfigState => ({
    webhook: '',
    secret: '',
    host: '',
    port: '',
    username: '',
    password: '',
    from: '',
    to: '',
    subject: '',
    ssl: false,
  });

  const defaultForm = () => ({
    name: '',
    type: '',
    template: '',
    remark: '',
    receiveAlertEnabled: false,
    statusEnabled: true,
  });

  const form = reactive(defaultForm());
  const state = reactive<NotifyConfigState>(defaultState());

  const isWebhookChannel = computed(() => WEBHOOK_CHANNELS.includes(form.type));
  const supportSecret = computed(() => supportSecretOf(form.type));
  const canTest = computed(() => {
    if (form.type === 'email') {
      return !!(state.host && state.username && state.to);
    }
    return isWebhookChannel.value && !!state.webhook;
  });
  const templatePlaceholder = `【DockYard 部署】\${serviceName} 部署\${status}\n任务 #\${taskId}\n版本：\${tag}\n触发人：\${triggerBy}\n耗时：\${cost}\n原因：\${error}\n时间：\${time}`;

  // 组装 buildNotifyConfig 所需的表单片段（复用服务通知的参数组装逻辑）
  const formFragment = computed(() => ({
    notifyChannel: form.type,
    notifyWebhook: '',
    notifyConfig: state,
    notifyTemplate: form.template,
  }));

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await listNotifyChannels();
      tableData.value = res.data || [];
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const openCreate = () => {
    isEdit.value = false;
    editingId.value = null;
    Object.assign(form, defaultForm());
    Object.assign(state, defaultState());
    drawerVisible.value = true;
  };

  const openEdit = (record: NotifyChannelItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    Object.assign(form, {
      name: record.name,
      type: record.type,
      template: record.template || '',
      remark: record.remark || '',
      receiveAlertEnabled: record.receiveAlert === 1,
      statusEnabled: record.status === 1,
    });
    Object.assign(state, defaultState());
    applyNotifyConfig(formFragment.value, record.config);
    drawerVisible.value = true;
  };

  const onSave = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return;
    }
    saving.value = true;
    try {
      await saveNotifyChannel({
        id: editingId.value || undefined,
        name: form.name,
        type: form.type,
        config: buildNotifyConfig(formFragment.value),
        template: form.template || undefined,
        receiveAlert: form.receiveAlertEnabled ? 1 : 0,
        status: form.statusEnabled ? 1 : 0,
        remark: form.remark || undefined,
      });
      Message.success(t('notifyChannel.saveSuccess'));
      drawerVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  /** 编辑中发送测试（已保存按 ID，未保存按类型+参数） */
  const onTest = async () => {
    testing.value = true;
    try {
      await testGlobalNotifyChannel(
        editingId.value
          ? { id: editingId.value, template: form.template || undefined }
          : {
              type: form.type,
              config: buildNotifyConfig(formFragment.value),
              template: form.template || undefined,
            }
      );
      Message.success(t('notifyChannel.testSuccess'));
    } catch {
      // 请求层已统一提示
    } finally {
      testing.value = false;
    }
  };

  /** 列表直接对已保存渠道发送测试 */
  const onTestSaved = async (record: NotifyChannelItem) => {
    testingId.value = record.id;
    try {
      await testGlobalNotifyChannel({ id: record.id });
      Message.success(t('notifyChannel.testSuccess'));
    } catch {
      // 请求层已统一提示
    } finally {
      testingId.value = null;
    }
  };

  const onDelete = async (record: NotifyChannelItem) => {
    try {
      await deleteNotifyChannel(record.id);
      Message.success(t('notifyChannel.deleteSuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  onMounted(() => {
    loadData();
  });
</script>

<style scoped lang="less">
  .system-notify {
    .desc {
      margin-bottom: 16px;
    }

    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }
</style>
