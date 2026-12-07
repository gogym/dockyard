<template>
  <a-drawer
    v-model:visible="drawerVisible"
    :title="isEdit ? t('serviceList.editTitle') : t('serviceList.createTitle')"
    :width="720"
    unmount-on-close
  >
    <a-form ref="formRef" :model="form" layout="vertical">
      <a-alert v-if="draftAvailable" type="info" class="draft-alert">
        {{ t('serviceList.draftFound') }}
        <template #action>
          <a-space size="mini">
            <a-link @click="restoreDraft">{{
              t('serviceList.draftRestore')
            }}</a-link>
            <a-link @click="discardDraft">{{
              t('serviceList.draftDiscard')
            }}</a-link>
          </a-space>
        </template>
      </a-alert>
      <a-row :gutter="16">
        <a-col :span="12">
          <a-form-item
            field="name"
            :label="t('serviceList.colName')"
            :rules="[
              { required: true, message: t('serviceList.nameRequired') },
              {
                match: /^[A-Za-z0-9_-]+$/,
                message: t('serviceList.namePatternInvalid'),
              },
            ]"
            :help="t('serviceList.nameHint')"
          >
            <a-input
              v-model="form.name"
              :max-length="64"
              placeholder="dockyard-server"
            />
          </a-form-item>
        </a-col>
        <a-col :span="12">
          <a-form-item
            field="displayName"
            :label="t('serviceList.colDisplayName')"
          >
            <a-input v-model="form.displayName" :max-length="64" />
          </a-form-item>
        </a-col>
      </a-row>
      <a-form-item field="serviceType" :label="t('serviceList.colServiceType')">
        <a-radio-group v-model="form.serviceType">
          <a-radio value="backend">{{ t('serviceList.typeBackend') }}</a-radio>
          <a-radio value="frontend">{{
            t('serviceList.typeFrontend')
          }}</a-radio>
          <a-radio value="infra">{{ t('serviceList.typeInfra') }}</a-radio>
        </a-radio-group>
      </a-form-item>

      <!-- 构建执行：先选执行机器再编排步骤，构建类步骤（源码构建）的工具链下拉按所选构建机过滤 -->
      <a-divider orientation="left">{{
        t('serviceList.buildExecSection')
      }}</a-divider>
      <a-form-item
        field="buildServerId"
        :label="t('serviceList.buildServer')"
        required
        :help="t('serviceList.buildServerHint')"
      >
        <div class="builder-field">
          <a-select
            v-model="form.buildServerId"
            :placeholder="t('serviceList.buildServerPlaceholder')"
          >
            <a-option
              v-if="staleBuildServerId"
              :value="form.buildServerId"
              disabled
            >
              {{ buildServerStaleText }}
            </a-option>
            <a-option
              v-for="srv in builderOptions"
              :key="srv.id"
              :value="srv.id"
            >
              {{ srv.name
              }}{{
                srv.isLocal
                  ? `（${t('serviceList.localBuildHint')}）`
                  : `（${srv.host}）`
              }}
            </a-option>
          </a-select>
          <!-- 提醒占整行放到下拉框下方，避免挤压下拉框宽度 -->
          <div v-if="builderMissing" class="builder-warning">
            {{ t('serviceList.buildServerMissingInline') }}
          </div>
        </div>
      </a-form-item>
      <a-form-item
        field="defaultServerId"
        :label="t('serviceList.defaultServer')"
        :help="t('serviceList.defaultServerHint')"
      >
        <a-select
          v-model="form.defaultServerId"
          allow-clear
          :placeholder="t('serviceList.defaultServerPlaceholder')"
        >
          <a-option
            v-if="staleDefaultServer"
            :value="form.defaultServerId"
            disabled
          >
            {{ defaultServerStaleText }}
          </a-option>
          <a-option v-for="srv in targetOptions" :key="srv.id" :value="srv.id"
            >{{ srv.name
            }}{{
              srv.isLocal
                ? `（${t('serviceList.localMachineHost')}）`
                : `（${srv.host}）`
            }}</a-option
          >
        </a-select>
      </a-form-item>

      <!-- 步骤编排（步骤列表、模板库、导入导出与配置弹窗见 components/pipeline-step-editor.vue） -->
      <a-form-item
        :label="t('serviceList.pipelineSteps')"
        :help="t('serviceList.pipelineStepsHint')"
      >
        <PipelineStepEditor
          v-model:steps="form.pipelineSteps"
          v-model:selected-index="selectedStepIndex"
          :deploy-dir="form.deployDir"
          :service-name="form.name"
          :variables="form.variables"
          :deploy-type="form.deployType"
          :service-type="form.serviceType"
          :credentials="credentials"
          :host-toolchain-options="hostToolchainOptions"
          :toolchain-scope-machine="toolchainScopeMachine"
          :toolchain-machine-missing="staleBuildServerId"
          @sync-deploy-dir="onSyncDeployDir"
          @service-template-applied="onSvcTplMeta"
        />
      </a-form-item>

      <a-row :gutter="16">
        <a-col :span="12">
          <a-form-item
            field="deployDir"
            :label="t('serviceList.deployDir')"
            :help="t('serviceList.deployDirHint')"
          >
            <a-input
              v-model="form.deployDir"
              :placeholder="t('serviceList.stepDeployDirPh')"
            />
          </a-form-item>
        </a-col>
        <a-col :span="12">
          <a-form-item
            field="tagEnvKey"
            :label="t('serviceList.tagEnvKey')"
            :help="t('serviceList.tagEnvKeyHint')"
          >
            <a-input
              v-model="form.tagEnvKey"
              placeholder="GATEWAY_IMAGE_TAG"
              allow-clear
            />
          </a-form-item>
        </a-col>
      </a-row>
      <a-row :gutter="16">
        <a-col :span="12">
          <a-form-item
            field="defaultTag"
            :label="t('serviceList.colDefaultTag')"
          >
            <a-input
              v-model="form.defaultTag"
              :max-length="64"
              placeholder="latest"
            />
          </a-form-item>
        </a-col>
        <a-col :span="12">
          <a-form-item field="sortOrder" :label="t('serviceList.sortOrder')">
            <a-input-number
              v-model="form.sortOrder"
              :min="0"
              :max="9999"
              style="width: 100%"
            />
          </a-form-item>
        </a-col>
      </a-row>
      <!-- 变量组 -->
      <a-divider orientation="left">{{
        t('serviceList.variablesSection')
      }}</a-divider>
      <div class="variables-editor">
        <div
          v-for="(row, idx) in form.variables"
          :key="idx"
          class="variable-row"
        >
          <a-input
            v-model="row.key"
            :max-length="64"
            :placeholder="t('serviceList.variablesKeyPh')"
            style="width: 220px"
          />
          <a-input
            v-model="row.value"
            :max-length="500"
            :placeholder="t('serviceList.variablesValuePh')"
            style="flex: 1"
          />
          <a-button
            size="mini"
            type="text"
            status="danger"
            @click="removeVariable(idx)"
          >
            <template #icon><icon-delete /></template>
          </a-button>
        </div>
        <a-button size="small" type="outline" @click="addVariable">
          <template #icon><icon-plus /></template>
          {{ t('serviceList.variablesAdd') }}
        </a-button>
        <div class="section-hint">{{ t('serviceList.variablesHint') }}</div>
      </div>

      <!-- 自动触发 -->
      <a-divider orientation="left">{{
        t('serviceList.triggerSection')
      }}</a-divider>
      <a-form-item :label="t('serviceList.webhookEnabled')">
        <a-switch v-model="form.webhookEnabled" />
      </a-form-item>
      <template v-if="form.webhookEnabled">
        <a-form-item :label="t('serviceList.webhookUrl')">
          <div class="webhook-url">
            <a-input
              :model-value="webhookUrl"
              readonly
              :placeholder="t('serviceList.webhookUrlEmpty')"
            />
            <a-button size="small" type="outline" @click="copyWebhookUrl">{{
              t('serviceList.webhookCopy')
            }}</a-button>
            <a-popconfirm
              :content="t('serviceList.webhookRegenerateConfirm')"
              @ok="onRegenerateToken"
            >
              <a-button
                v-if="has(['service:edit'])"
                size="small"
                type="outline"
                status="warning"
              >
                {{ t('serviceList.webhookRegenerate') }}
              </a-button>
            </a-popconfirm>
          </div>
        </a-form-item>
        <a-form-item
          :label="t('serviceList.webhookBranch')"
          :help="t('serviceList.webhookBranchHint')"
        >
          <a-input
            v-model="form.webhookBranch"
            :max-length="128"
            placeholder="release-*"
            allow-clear
          />
        </a-form-item>
      </template>
      <a-form-item :label="t('serviceList.cronEnabled')">
        <a-switch v-model="form.cronEnabled" />
      </a-form-item>
      <a-form-item
        v-if="form.cronEnabled"
        :label="t('serviceList.cronExpression')"
        required
        :help="t('serviceList.cronHint')"
      >
        <CronEditor v-model="form.cronExpression" />
        <div v-if="cronNextText" class="cron-next">{{ cronNextText }}</div>
      </a-form-item>

      <!-- 通知（全局渠道多选，渠道在 系统管理-通知渠道 统一维护） -->
      <a-divider orientation="left">{{
        t('serviceList.notifySection')
      }}</a-divider>
      <a-form-item
        field="notifyChannelIds"
        :label="t('serviceList.notifyChannels')"
      >
        <!-- FormItem 内容区为 flex 布局，下拉框与说明需包进 width:100% 容器，说明才能各占一行到下拉框下方 -->
        <div class="notify-field">
          <a-select
            v-model="form.notifyChannelIds"
            multiple
            allow-clear
            :placeholder="t('serviceList.notifyChannelsPlaceholder')"
          >
            <a-option v-for="ch in notifyChannels" :key="ch.id" :value="ch.id">
              {{ ch.name }}（{{ t(`notifyChannel.type.${ch.type}`) }}）{{
                ch.status === 1 ? '' : ` · ${t('notifyChannel.statusDisabled')}`
              }}
            </a-option>
          </a-select>
          <div class="section-hint">{{
            t('serviceList.notifyChannelsHint')
          }}</div>
          <div class="section-hint">{{
            t('serviceList.notifyChannelsManage')
          }}</div>
        </div>
      </a-form-item>

      <a-form-item
        :label="t('serviceList.approvalRequired')"
        :help="t('serviceList.approvalRequiredHint')"
      >
        <a-switch v-model="form.approvalRequired" />
      </a-form-item>
      <a-form-item
        :label="t('serviceList.notifySuccess')"
        :help="t('serviceList.notifySuccessHint')"
      >
        <a-switch v-model="form.notifySuccessEnabled" />
      </a-form-item>
      <a-form-item
        :label="t('serviceList.cleanWorkspace')"
        :help="t('serviceList.cleanWorkspaceHint')"
      >
        <a-switch v-model="form.cleanWorkspaceEnabled" />
      </a-form-item>
      <a-form-item
        :label="t('serviceList.autoRollback')"
        :help="t('serviceList.autoRollbackHint')"
      >
        <a-switch v-model="form.autoRollbackEnabled" />
      </a-form-item>

      <a-form-item field="status" :label="t('serviceList.colStatus')">
        <a-switch
          v-model="form.statusEnabled"
          :checked-value="true"
          :unchecked-value="false"
        />
      </a-form-item>
      <a-form-item field="remark" :label="t('serviceList.colRemark')">
        <a-textarea
          v-model="form.remark"
          :max-length="255"
          :auto-size="{ minRows: 2, maxRows: 4 }"
        />
      </a-form-item>
    </a-form>
    <template #footer>
      <a-space>
        <a-button @click="drawerVisible = false">{{
          t('serviceList.cancel')
        }}</a-button>
        <a-button
          v-if="has(['service:edit'])"
          type="primary"
          :loading="saving"
          @click="onSave"
        >
          {{ t('serviceList.save') }}
        </a-button>
      </a-space>
    </template>
  </a-drawer>
</template>

<script setup lang="ts">
  import { computed, reactive, ref, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import usePermission from '@/hooks/permission';
  import { useFormDraft } from '@/hooks/form-draft';
  import {
    regenerateWebhookToken,
    saveService,
    type PipelineStep,
    type ServiceItem,
    type ServiceSaveData,
  } from '@/api/service';
  import type { Id } from '@/api/id';
  import type { CredentialItem } from '@/api/credential';
  import {
    isBuilderServer,
    isTargetServer,
    type ServerItem,
  } from '@/api/server';
  import type { ToolchainItem } from '@/api/toolchain';
  import type { NotifyChannelItem } from '@/api/notify';
  import CronEditor from '@/components/cron-editor/index.vue';
  import { cronNext, hasCronSpecialSyntax, isValidCron } from '@/utils/cron';
  import { copyToClipboard } from '@/utils/clipboard';
  import PipelineStepEditor from './pipeline-step-editor.vue';
  import type { ServiceTemplate } from '../composables/use-service-templates';
  import {
    migrateServiceFiles,
    normalizeSteps,
    toEditSteps,
    validateStep,
    validateStepNames,
  } from '../composables/use-pipeline-steps';

  const props = defineProps<{
    /** 启用中的服务器：构建机/默认部署目标下拉与工具链归属机器过滤都依赖它 */
    servers: ServerItem[];
    credentials: CredentialItem[];
    toolchains: ToolchainItem[];
    notifyChannels: NotifyChannelItem[];
  }>();

  /** 保存成功：父组件刷新列表 */
  const emit = defineEmits<{ (e: 'saved'): void }>();

  const { t } = useI18n();
  const { has } = usePermission();

  const drawerVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  const saving = ref(false);
  const formRef = ref();
  const selectedStepIndex = ref(-1);

  const defaultForm = () => ({
    name: '',
    displayName: '',
    deployType: 'docker_compose',
    serviceType: 'backend',
    deployDir: '',
    tagEnvKey: '',
    defaultTag: 'latest',
    sortOrder: 0,
    remark: '',
    statusEnabled: true,
    pipelineSteps: [] as PipelineStep[],
    variables: [] as { key: string; value: string }[],
    defaultServerId: undefined as Id | undefined,
    buildServerId: undefined as Id | undefined,
    webhookToken: '',
    webhookBranch: '',
    webhookEnabled: false,
    cronExpression: '',
    cronEnabled: false,
    notifyChannelIds: [] as Id[],
    approvalRequired: false,
    notifySuccessEnabled: false,
    cleanWorkspaceEnabled: false,
    autoRollbackEnabled: false,
  });
  const form = reactive(defaultForm());

  // ==================== 表单草稿（防丢失） ====================
  const formDraft = useFormDraft(form);
  const pendingDraft = ref<Partial<typeof form> | null>(null);
  const draftAvailable = computed(() => !!pendingDraft.value);

  /** 打开抽屉时绑定草稿 key，返回已存草稿（供提示恢复） */
  const beginDraft = (key: string) => {
    pendingDraft.value = formDraft.attach(key);
  };
  const restoreDraft = () => {
    formDraft.restore(pendingDraft.value);
    pendingDraft.value = null;
    selectedStepIndex.value = form.pipelineSteps.length > 0 ? 0 : -1;
    Message.success(t('serviceList.draftRestored'));
  };
  const discardDraft = () => {
    formDraft.clear();
    pendingDraft.value = null;
  };

  /**
   * 可作为构建机的服务器：用途为“仅构建”或“两者”（存量数据 role 为空按仅部署处理）
   * 平台本机内置记录 role=builder，自动入选；选中后构建类步骤在本机直接执行（不经 SSH）
   */
  const builderOptions = computed(() =>
    props.servers.filter((item) => isBuilderServer(item))
  );

  /**
   * 可作为部署目标的服务器：用途为“仅部署”或“两者”。
   * 「仅构建」（如只做编译的平台本机）不能出现在默认部署服务器下拉里——后端保存服务时就按同口径拒绝
   */
  const targetOptions = computed(() =>
    props.servers.filter((item) => isTargetServer(item))
  );

  /**
   * 宿主机步骤的工具链下拉：只列出与执行机器匹配的工具链
   * （选了远程构建机 → 仅该构建机上的；选了平台本机内置记录或未选 → 仅平台本机上的，与后端注入逻辑一致）
   */
  const hostToolchainOptions = computed(() => {
    // 工具链恒归属一台真实服务器（平台本机 = is_local=1 记录的真实 id，不再用空 serverId 表示本机）；
    // 未配置构建机时引擎退回平台本机执行，故同样按本机记录的 id 取工具链
    const machineId =
      form.buildServerId ||
      props.servers.find((item) => item.isLocal)?.id ||
      '';
    // 工具链 serverId 与服务表单的机器 ID 分别来自两个接口，字符串归一后再比对
    return props.toolchains.filter(
      (item) => String(item.serverId ?? '') === String(machineId)
    );
  });

  /** 工具链下拉限定机器的展示名 */
  const toolchainScopeMachine = computed(() => {
    if (!form.buildServerId) {
      return t('toolchainList.localMachine');
    }
    return (
      builderOptions.value.find(
        (item) => String(item.id) === String(form.buildServerId)
      )?.name || t('serviceList.buildServerMissingLabel')
    );
  });

  /** 构建类步骤类型：这些步骤在构建机执行，编排中存在时必须显式选择构建机（含平台本机内置记录） */
  const BUILD_STEP_TYPES = [
    'git_checkout',
    'docker_run',
    'docker_build',
    'docker_push',
    'docker_login',
    'image_transfer',
  ];

  /** 编排中的构建类步骤 */
  const buildSteps = computed(() =>
    form.pipelineSteps.filter((step) => BUILD_STEP_TYPES.includes(step.type))
  );

  /** 构建机失效：未选择，或指向的服务器已不在可选构建机列表中（被删除/禁用，或用途改成了仅部署）：界面提示 + 保存拦截 */
  const staleBuildServerId = computed(() => {
    const id = form.buildServerId;
    return (
      id != null &&
      !builderOptions.value.some((item) => String(item.id) === String(id))
    );
  });
  const builderMissing = computed(
    () =>
      buildSteps.value.length > 0 &&
      (!form.buildServerId || staleBuildServerId.value)
  );

  /** 残留构建机值的提示文案：机器还在列表但用途已不含构建时，说清是用途问题而不是“已删除” */
  const buildServerStaleText = computed(() => {
    const id = form.buildServerId;
    const machine = props.servers.find(
      (item) => String(item.id) === String(id)
    );
    return machine
      ? t('serviceList.nonBuilderServerOption', { name: machine.name })
      : t('serviceList.staleServerOption', { id });
  });

  /** 默认部署目标失效：指向的服务器已不可选（被删除/禁用，或用途改成了仅构建），可清除后重选 */
  const staleDefaultServer = computed(() => {
    const id = form.defaultServerId;
    return (
      id != null &&
      !targetOptions.value.some((item) => String(item.id) === String(id))
    );
  });

  /** 残留部署目标值的提示文案（同上区分“已删除”与“用途不符”） */
  const defaultServerStaleText = computed(() => {
    const id = form.defaultServerId;
    const machine = props.servers.find(
      (item) => String(item.id) === String(id)
    );
    return machine
      ? t('serviceList.nonTargetServerOption', { name: machine.name })
      : t('serviceList.staleServerOption', { id });
  });

  /** Webhook 回调地址（开发模式用当前站点代理路径，生产用环境变量基地址） */
  const webhookUrl = computed(() => {
    if (!form.webhookToken) {
      return '';
    }
    const base =
      import.meta.env.MODE === 'development'
        ? `${window.location.origin}/api/jenkins`
        : String(
            import.meta.env.VITE_API_BASE_URL ||
              `${window.location.origin}/api/jenkins`
          );
    return `${base.replace(/\/+$/, '')}/webhook/${form.webhookToken}`;
  });

  // ==================== 定时构建 ====================
  /** cron 下次执行时间预览（L/W/# 特殊语法可保存但无法计算预览） */
  const cronNextText = computed(() => {
    if (!form.cronEnabled || !form.cronExpression.trim()) {
      return '';
    }
    if (!isValidCron(form.cronExpression)) {
      return '';
    }
    if (hasCronSpecialSyntax(form.cronExpression)) {
      return t('serviceList.cronNextRunSpecial');
    }
    const [next] = cronNext(form.cronExpression, 1);
    if (!next) {
      return '';
    }
    const pad = (n: number) => String(n).padStart(2, '0');
    return t('serviceList.cronNextRun', {
      time: `${next.getFullYear()}-${pad(next.getMonth() + 1)}-${pad(
        next.getDate()
      )} ${pad(next.getHours())}:${pad(next.getMinutes())}:${pad(
        next.getSeconds()
      )}`,
    });
  });

  // ==================== 通知渠道（全局渠道多选） ====================
  // 渠道参数维护与测试发送已移至系统管理-通知渠道（views/system/notify），
  // 服务侧仅选用渠道；部署成败通知投递到选用渠道（渠道模板渲染），告警推送由渠道接收告警开关控制

  // ==================== 变量组 ====================

  const addVariable = () => {
    form.variables.push({ key: '', value: '' });
  };

  const removeVariable = (idx: number) => {
    form.variables.splice(idx, 1);
  };

  /** 变量组行转对象（空行丢弃，全空返回 undefined 表示不修改后端语义） */
  const variablesToObject = (): Record<string, string> | undefined => {
    const rows = form.variables.filter(
      (row) => row.key.trim() && row.value.trim()
    );
    if (!rows.length) {
      return undefined;
    }
    const result: Record<string, string> = {};
    rows.forEach((row) => {
      result[row.key.trim()] = row.value;
    });
    return result;
  };

  /** 补全弹窗回填服务级部署目录（仅在为空时写入，避免覆盖用户已配置值） */
  const onSyncDeployDir = (value: string) => {
    if (!form.deployDir.trim()) {
      form.deployDir = value;
    }
  };

  // ==================== 服务模板（整套编排快照） ====================

  /** 套用服务模板时随步骤一起落位的服务级字段（步骤数组由编排组件通过 update:steps 写回） */
  const onSvcTplMeta = (
    meta: Omit<ServiceTemplate, 'id' | 'name' | 'savedAt' | 'steps'>
  ) => {
    form.variables = meta.variables;
    form.deployDir = meta.deployDir;
    form.deployType = meta.deployType;
    form.serviceType = meta.serviceType;
  };

  /**
   * 旧服务兼容预填：pipelineSteps 为空时按旧 deployType 合成等价步骤（与后端合成规则一致）
   * 服务级 healthCheckUrl 已废弃，这里仅把存量值转成一个 health_check 步骤，避免老服务丢健康检查
   */
  const synthPrefill = (record: ServiceItem): PipelineStep[] => {
    const steps: PipelineStep[] = [];
    if (record.deployType === 'custom_script') {
      let commands: string[] = [];
      try {
        const parsed = JSON.parse(record.scriptCommands || '[]');
        if (Array.isArray(parsed)) {
          commands = parsed.map(String);
        }
      } catch {
        // 忽略解析失败，交给用户重填
      }
      steps.push({
        type: 'script',
        name: t('serviceList.stepType_script'),
        config: { commandsText: commands.join('\n') },
      });
    } else {
      steps.push({
        type: 'compose_deploy',
        name: t('serviceList.stepType_compose_deploy'),
        config: { deployDir: record.deployDir || '' },
      });
    }
    if (record.healthCheckUrl) {
      steps.push({
        type: 'health_check',
        name: t('serviceList.stepType_health_check'),
        config: {
          url: record.healthCheckUrl,
          timeoutSeconds: record.healthTimeoutSeconds,
          intervalSeconds: record.healthIntervalSeconds,
        },
      });
    }
    return steps;
  };

  // ==================== 打开与保存 ====================

  const openCreate = () => {
    isEdit.value = false;
    editingId.value = null;
    Object.assign(form, defaultForm());
    selectedStepIndex.value = -1;
    beginDraft('service.create');
    drawerVisible.value = true;
  };

  const openEdit = (record: ServiceItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    // 部署文件已改为「下发部署文件」步骤级配置：旧服务的服务级文件一次性迁入首个空步骤
    const serviceFiles = (record.deployFiles || []).map((file) => ({
      path: file.path,
      content: file.content,
      mode: file.mode || '644',
    }));
    const steps = record.pipelineSteps?.length
      ? toEditSteps(JSON.parse(JSON.stringify(record.pipelineSteps)))
      : synthPrefill(record);
    Object.assign(form, {
      name: record.name,
      displayName: record.displayName,
      deployType: record.deployType,
      serviceType: record.serviceType,
      deployDir: record.deployDir || '',
      tagEnvKey: record.tagEnvKey,
      defaultTag: record.defaultTag,
      sortOrder: record.sortOrder,
      remark: record.remark,
      statusEnabled: record.status === 1,
      // 深拷贝避免直接改表格数据；旧数据无步骤时按 deployType 预填；后端配置还原为编辑态
      pipelineSteps: migrateServiceFiles(steps, serviceFiles),
      variables: record.variables
        ? Object.entries(record.variables).map(([key, value]) => ({
            key,
            value: String(value),
          }))
        : [],
      defaultServerId: record.defaultServerId ?? undefined,
      buildServerId: record.buildServerId ?? undefined,
      webhookToken: record.webhookToken || '',
      webhookBranch: record.webhookBranch || '',
      webhookEnabled: record.webhookEnabled === 1,
      cronExpression: record.cronExpression || '',
      cronEnabled: record.cronEnabled === 1,
      notifyChannelIds: [...(record.notifyChannelIds || [])],
      approvalRequired: record.approvalRequired === 1,
      notifySuccessEnabled: record.notifySuccess === 1,
      cleanWorkspaceEnabled: record.cleanWorkspace === 1,
      autoRollbackEnabled: record.autoRollback === 1,
    });
    selectedStepIndex.value = form.pipelineSteps.length > 0 ? 0 : -1;
    beginDraft(`service.edit.${record.id}`);
    drawerVisible.value = true;
  };

  defineExpose({ openCreate, openEdit });

  /**
   * 实际提交保存（校验通过、构建机确认后调用）
   * <p>
   * 不提交服务级 deployFiles：文件已随「下发部署文件」步骤提交，
   * 旧服务打开时已迁入步骤，这里清空可避免回退到旧数据
   */
  const doSave = async () => {
    saving.value = true;
    try {
      const data: ServiceSaveData = {
        id: editingId.value || undefined,
        name: form.name,
        displayName: form.displayName || form.name,
        deployType: form.deployType,
        serviceType: form.serviceType,
        deployDir: form.deployDir,
        defaultTag: form.defaultTag,
        tagEnvKey: form.tagEnvKey,
        sortOrder: form.sortOrder,
        remark: form.remark,
        status: form.statusEnabled ? 1 : 0,
        variables: variablesToObject(),
        defaultServerId: form.defaultServerId,
        buildServerId: form.buildServerId ?? null,
        webhookBranch: form.webhookBranch,
        webhookEnabled: form.webhookEnabled ? 1 : 0,
        cronExpression: form.cronExpression,
        cronEnabled: form.cronEnabled ? 1 : 0,
        notifyChannelIds: form.notifyChannelIds,
        approvalRequired: form.approvalRequired ? 1 : 0,
        notifySuccess: form.notifySuccessEnabled ? 1 : 0,
        cleanWorkspace: form.cleanWorkspaceEnabled ? 1 : 0,
        autoRollback: form.autoRollbackEnabled ? 1 : 0,
      };
      if (form.pipelineSteps.length > 0) {
        data.pipelineSteps = normalizeSteps(form.pipelineSteps);
      }
      await saveService(data);
      Message.success(t('serviceList.saveSuccess'));
      formDraft.clear();
      pendingDraft.value = null;
      drawerVisible.value = false;
      emit('saved');
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  const onSave = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return;
    }
    // 变量组 KEY 校验
    for (const row of form.variables) {
      if (row.key && !/^[A-Z][A-Z0-9_]*$/.test(row.key.trim())) {
        Message.error(t('serviceList.variablesKeyInvalid'));
        return;
      }
    }
    // 定时启用时表达式必填且语法合法
    if (form.cronEnabled && !form.cronExpression.trim()) {
      Message.error(t('serviceList.cronRequired'));
      return;
    }
    if (form.cronEnabled && !isValidCron(form.cronExpression)) {
      Message.error(t('serviceList.cronInvalid'));
      return;
    }
    // 逐步骤校验（校验规则见 composables/use-pipeline-steps.ts，与步骤弹窗确认共用）
    for (let i = 0; i < form.pipelineSteps.length; i++) {
      const error = validateStep(form.pipelineSteps[i], t);
      if (error) {
        selectedStepIndex.value = i;
        Message.error(
          t('serviceList.stepValidationError', { index: i + 1 }) + error
        );
        return;
      }
    }
    // 部署文件校验（路径/重复/内容）已由各步骤的 validateStep 完成
    // 步骤名称：弹窗确认时已校验，但配置实时写回且取消不回滚，故保存前再整体校一次（空名/重名）
    const nameError = validateStepNames(form.pipelineSteps, t);
    if (nameError) {
      selectedStepIndex.value = nameError.index;
      Message.error(
        t('serviceList.stepValidationError', { index: nameError.index + 1 }) +
          nameError.message
      );
      return;
    }
    // 构建类步骤必须显式选择构建机（平台本机内置记录也是显式选项，不再隐式回退）
    if (builderMissing.value) {
      Message.error(t('serviceList.buildServerMissingInline'));
      return;
    }
    await doSave();
  };

  const copyWebhookUrl = async () => {
    if (!webhookUrl.value) {
      return;
    }
    try {
      await copyToClipboard(webhookUrl.value);
      Message.success(t('serviceList.webhookCopySuccess'));
    } catch {
      // 两条路径都不可用时直接展示完整地址，让用户手动复制
      Message.info(webhookUrl.value);
    }
  };

  const onRegenerateToken = async () => {
    if (!editingId.value) {
      return;
    }
    try {
      const res = await regenerateWebhookToken(editingId.value);
      form.webhookToken = res.data?.webhookToken || '';
      Message.success(t('serviceList.webhookRegenerateSuccess'));
    } catch {
      // 请求层已统一提示
    }
  };

  // 抽屉关闭：落盘未写入的草稿并停止监听（保留草稿供下次恢复）
  watch(drawerVisible, (visible) => {
    if (!visible) {
      formDraft.detach();
      pendingDraft.value = null;
    }
  });
</script>

<style scoped lang="less">
  // 抽屉内容 teleport 到 body，样式必须放在 scoped 顶层
  .draft-alert {
    margin-bottom: 12px;
  }

  // 构建机下拉 + 下方提醒（占整行，不和下拉框并排）
  .builder-field {
    width: 100%;
  }

  // 未选择构建机提示（跟随“构建机”下拉）
  .builder-warning {
    margin-top: 4px;
    color: rgb(var(--orange-6));
    font-size: 12px;
    line-height: 1.5;
  }

  .cron-next {
    margin-top: 4px;
    color: var(--color-text-3);
    font-size: 12px;
  }

  // 步骤编排区（步骤列表、模板卡片、步骤选择面板）样式已随 components/pipeline-step-editor.vue 迁移
  .variables-editor {
    width: 100%;

    .variable-row {
      display: flex;
      gap: 8px;
      align-items: center;
      margin-bottom: 8px;
    }

    .section-hint {
      margin-top: 8px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .webhook-url {
    display: flex;
    gap: 8px;
    align-items: center;
    width: 100%;
  }

  // 通知渠道多选：占满 FormItem 内容区，说明固定在下方各占一行
  .notify-field {
    width: 100%;

    .section-hint {
      margin-top: 8px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }
</style>
