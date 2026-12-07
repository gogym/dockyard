<template>
  <!-- 发起部署对话框 -->
  <a-modal
    v-model:visible="visible"
    :title="t('deployList.createTitle')"
    :width="520"
    :mask-closable="false"
    unmount-on-close
    @before-ok="onCreateSubmit"
  >
    <a-form ref="formRef" :model="form" layout="vertical">
      <a-form-item
        field="serverId"
        :label="t('deployList.colServer')"
        :rules="[{ required: true, message: t('deployList.serverRequired') }]"
      >
        <a-select
          v-model="form.serverId"
          :placeholder="t('deployList.serverPlaceholder')"
          allow-clear
        >
          <a-option v-if="staleTarget" :value="form.serverId" disabled>
            {{ targetStaleText }}
          </a-option>
          <a-option v-for="s in targetOptions" :key="s.id" :value="s.id">
            {{ s.name }}（{{ serverHostLabel(s) }}）
          </a-option>
        </a-select>
      </a-form-item>
      <!-- 服务器归属环境提示：冻结期警示 / 环境约束说明 -->
      <a-alert
        v-if="envInfo"
        :type="envInfo.frozen === 1 ? 'warning' : 'info'"
        class="create-env-alert"
      >
        <template v-if="envInfo.frozen === 1">
          {{
            t('deployList.envFrozenAlert', {
              name: envInfo.name,
              reason: envInfo.frozenReason || t('envList.frozenDefaultReason'),
            })
          }}
        </template>
        <template v-else>{{
          t('deployList.envNotice', { name: envInfo.name })
        }}</template>
      </a-alert>
      <a-form-item
        field="serviceIds"
        :label="t('deployList.services')"
        :rules="[{ required: true, message: t('deployList.servicesRequired') }]"
      >
        <a-select
          v-model="form.serviceIds"
          multiple
          allow-search
          :placeholder="t('deployList.servicesPlaceholder')"
        >
          <a-option
            v-for="s in services"
            :key="s.id"
            :value="s.id"
            :label="serviceOptionLabel(s)"
          >
            {{ serviceOptionLabel(s) }}
          </a-option>
        </a-select>
      </a-form-item>
      <a-form-item field="action" :label="t('deployList.colAction')">
        <a-radio-group v-model="form.action">
          <a-radio value="update">update</a-radio>
          <a-radio value="restart">restart</a-radio>
          <a-radio value="stop">stop</a-radio>
          <a-radio value="start">start</a-radio>
        </a-radio-group>
      </a-form-item>
      <a-form-item
        field="deployTag"
        :label="t('deployList.deployTag')"
        :rules="[
          { required: true, message: t('deployList.deployTagRequired') },
        ]"
        :help="t('deployList.deployTagHint')"
      >
        <a-input
          v-model="form.deployTag"
          :max-length="64"
          placeholder="latest / v1.2.0"
        >
          <template #append>
            <a-button size="mini" type="text" @click="autoTag">{{
              t('deployList.autoTag')
            }}</a-button>
          </template>
        </a-input>
      </a-form-item>
      <!-- 分支/标签覆盖：单服务 update 时可指定，替换流水线 git_checkout 步骤的 branch -->
      <a-form-item
        v-if="form.action === 'update' && form.serviceIds.length === 1"
        field="branch"
        :label="t('deployList.branch')"
        :help="t('deployList.branchHint')"
      >
        <a-select
          v-model="form.branch"
          :placeholder="t('deployList.branchPlaceholder')"
          allow-create
          allow-clear
          :loading="branchLoading"
          @dropdown-visible-change="onBranchDropdown"
        >
          <a-option v-for="r in branchOptions" :key="r" :value="r">{{
            r
          }}</a-option>
        </a-select>
      </a-form-item>
      <a-form-item field="profile" :label="t('deployList.profile')">
        <a-input
          v-model="form.profile"
          :max-length="32"
          placeholder="prod / test"
        />
      </a-form-item>
      <a-form-item field="jvmOpts" :label="t('deployList.jvmOpts')">
        <a-input
          v-model="form.jvmOpts"
          :max-length="200"
          placeholder="-Xms512m -Xmx1024m"
        />
      </a-form-item>
    </a-form>
  </a-modal>

  <!-- 部署前预检结果（通过与否均展示；通过时倒计时自动部署） -->
  <a-modal
    v-model:visible="preflightVisible"
    :title="t('deployList.preflightTitle')"
    :width="560"
    unmount-on-close
    @close="stopPreflightTimer"
  >
    <a-alert
      v-if="preflightPassed"
      type="success"
      :style="{ marginBottom: '12px' }"
    >
      {{ t('deployList.preflightPassedAlert', { n: preflightCountdown }) }}
    </a-alert>
    <a-alert v-else type="warning" :style="{ marginBottom: '12px' }">
      {{ t('deployList.preflightAlert') }}
    </a-alert>
    <div class="preflight-list">
      <div
        v-for="(item, idx) in preflightItems"
        :key="`${item.key}-${item.scope || ''}-${idx}`"
        class="preflight-item"
      >
        <span
          class="preflight-dot"
          :class="item.passed ? 'pass' : 'fail'"
        ></span>
        <span class="preflight-label">{{ preflightLabel(item) }}</span>
        <span class="preflight-msg">{{ item.message }}</span>
      </div>
    </div>
    <template #footer>
      <a-button @click="onPreflightCancel">{{
        t('deployList.cancel')
      }}</a-button>
      <a-button
        v-if="preflightPassed"
        type="primary"
        @click="onPreflightConfirm"
      >
        {{ t('deployList.preflightDeployNow', { n: preflightCountdown }) }}
      </a-button>
      <a-button v-else status="danger" @click="onPreflightConfirm">
        {{ t('deployList.preflightContinue') }}
      </a-button>
    </template>
  </a-modal>
</template>

<script setup lang="ts">
  /**
   * 发起部署弹窗：表单 + 预检 + 生产二次确认串成一条提交链路。
   * 与列表解耦后父组件只需在成功后刷新列表并打开日志（deployed 事件携带新建任务）
   */
  import { ref, reactive, computed, watch, onUnmounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import dayjs from 'dayjs';
  import {
    createDeploy,
    preflightDeploy,
    type PreflightItem,
    type PreflightResult,
    type TaskItem,
  } from '@/api/deploy';
  import { isTargetServer, type ServerItem } from '@/api/server';
  import { type ServiceItem } from '@/api/service';
  import { type EnvInfo } from '@/api/env';
  import { fetchRepoRefs } from '@/api/repo';
  import type { Id } from '@/api/id';
  import { confirmByInput } from '@/utils/confirm-input';

  const props = defineProps<{
    visible: boolean;
    servers: ServerItem[];
    services: ServiceItem[];
    envOptions: EnvInfo[];
    /** 打开时的默认目标（沿用列表当前的服务器筛选） */
    defaultServerId?: Id;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'deployed', tasks: TaskItem[]): void;
  }>();

  const { t } = useI18n();
  const formRef = ref();

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  const form = reactive({
    serverId: undefined as Id | undefined,
    serviceIds: [] as Id[],
    action: 'update',
    deployTag: 'latest',
    profile: '',
    jvmOpts: '',
    branch: '',
  });

  // ---------- 分支/标签覆盖（单服务 update 时可选，替换 git_checkout 步骤 branch） ----------
  const branchOptions = ref<string[]>([]);
  const branchLoading = ref(false);
  let branchLoaded = false;

  /** 拉取服务的分支/标签（ls-remote 直查远端），失败静默（下拉仍可手输） */
  const loadBranchOptions = async () => {
    if (form.serviceIds.length !== 1 || branchLoading.value) {
      return;
    }
    branchLoading.value = true;
    try {
      const res = await fetchRepoRefs(form.serviceIds[0], {
        customConfig: { showError: false },
      });
      branchOptions.value = [
        ...(res.data?.branches || []),
        ...(res.data?.tags || []),
      ].map((r) => r.name);
      branchLoaded = true;
    } catch {
      branchOptions.value = [];
    } finally {
      branchLoading.value = false;
    }
  };

  /** 下拉展开时懒加载；切服务/非单服务时清空选项与已选分支 */
  const onBranchDropdown = (dropdownVisible: boolean) => {
    if (dropdownVisible && !branchLoaded) {
      loadBranchOptions();
    }
  };

  watch(
    () => form.serviceIds.length,
    (n) => {
      branchLoaded = false;
      branchOptions.value = [];
      form.branch = '';
      if (n === 1) {
        loadBranchOptions();
      }
    }
  );

  /** 选中服务器归属的环境（弹窗内提示冻结/约束用） */
  const envInfo = computed(() => {
    const server = props.servers.find(
      (s) => String(s.id) === String(form.serverId)
    );
    if (!server?.envId) {
      return null;
    }
    return (
      props.envOptions.find((env) => String(env.id) === String(server.envId)) ||
      null
    );
  });

  /** 目标下拉的地址展示：平台本机记录无 SSH 信息，显示固定文案 */
  const serverHostLabel = (s: ServerItem): string =>
    s.isLocal ? t('deployList.localMachineHost') : s.host;

  /**
   * 服务选项文案：展示名与标识名（compose 服务名）不一致时一并给出，
   * 这样 allow-search 按任一名都能命中，服务多时不必逐条翻找
   */
  const serviceOptionLabel = (s: ServiceItem): string =>
    s.displayName && s.displayName !== s.name
      ? `${s.displayName}（${s.name}）`
      : s.name;

  /**
   * 可选部署目标：用途包含「部署」的服务器。
   * 仅构建的机器（如只做编译的平台本机）不能收到部署任务，后端创建任务时同样按这个口径拒绝
   */
  const targetOptions = computed(() => props.servers.filter(isTargetServer));

  /** 目标失效：指向的服务器已不可选（被删除/禁用，或用途改成了仅构建），显示提示选项引导重选 */
  const staleTarget = computed(
    () =>
      form.serverId != null &&
      !targetOptions.value.some((s) => String(s.id) === String(form.serverId))
  );

  /** 残留目标值的提示文案：机器还在列表但用途不符时，说清是用途问题而不是“已删除” */
  const targetStaleText = computed(() => {
    const server = props.servers.find(
      (s) => String(s.id) === String(form.serverId)
    );
    return server
      ? t('deployList.nonTargetServerOption', { name: server.name })
      : t('deployList.staleServerOption', { id: form.serverId });
  });

  /**
   * 每次打开重置表单：默认目标沿用列表筛选，其余回到初始值。
   * unmount-on-close 只销毁弹窗内容，组件实例常驻，不重置会把上一次的标签/JVM 参数带进来
   */
  watch(
    () => props.visible,
    (shown) => {
      if (!shown) {
        return;
      }
      form.serverId = props.defaultServerId;
      form.serviceIds = [];
      form.action = 'update';
      form.deployTag = 'latest';
      form.profile = '';
      form.jvmOpts = '';
      form.branch = '';
      branchLoaded = false;
      branchOptions.value = [];
    }
  );

  /** 自动生成镜像标签：时间戳格式，避免手输重复覆盖 */
  const autoTag = () => {
    form.deployTag = dayjs().format('YYYYMMDD-HHmmss');
  };

  // ---------- 部署前预检 ----------
  const preflightVisible = ref(false);
  const preflightItems = ref<PreflightItem[]>([]);
  const preflightPassed = ref(false);
  const preflightCountdown = ref(0);
  let preflightTimer: number | undefined;

  const stopPreflightTimer = () => {
    if (preflightTimer !== undefined) {
      window.clearInterval(preflightTimer);
      preflightTimer = undefined;
    }
  };

  /** 取消预检：停掉倒计时并关弹窗，回到创建表单；否则倒计时会在后台走完自动部署 */
  const onPreflightCancel = () => {
    stopPreflightTimer();
    preflightVisible.value = false;
  };

  /** 预检项名称（优先 i18n，缺失时用后端中文标签） */
  const preflightLabel = (item: PreflightItem): string => {
    const key = `deployList.preflight.${item.key}`;
    const text = t(key);
    const base = text === key ? item.label : text;
    return item.scope ? `${base} ${item.scope}` : base;
  };

  /** 执行预检；请求异常时不阻断部署（预检本身不应成为故障点） */
  const runPreflight = async (): Promise<PreflightResult | null> => {
    try {
      const res = await preflightDeploy(form.serverId!, form.serviceIds);
      return res.data || null;
    } catch {
      return null;
    }
  };

  /** 提交部署任务（预检通过或用户确认继续后调用） */
  const deploySubmitting = ref(false);

  const submitDeploy = async (): Promise<boolean> => {
    // 倒计时到点自动部署与手动确认、预检异常后的直接提交可能并发；
    // 重复提交会为同一批服务建出多条任务，先排队的那条只会被租约互斥挡掉，用户看到的是莫名失败
    if (deploySubmitting.value) {
      return false;
    }
    deploySubmitting.value = true;
    try {
      const created = await createDeploy({
        serverId: form.serverId!,
        serviceIds: form.serviceIds,
        action: form.action,
        deployTag: form.deployTag,
        profile: form.profile || undefined,
        jvmOpts: form.jvmOpts || undefined,
        branch:
          form.action === 'update' && form.serviceIds.length === 1
            ? form.branch || undefined
            : undefined,
      });
      Message.success(
        t('deployList.createSuccess', { count: created.data?.length || 0 })
      );
      emit('deployed', created.data || []);
      return true;
    } catch {
      return false;
    } finally {
      deploySubmitting.value = false;
    }
  };

  /**
   * 生产环境（profile 以 prod 开头）或 stop 动作：输入部署标签二次确认，避免误操作。
   * 用户取消时保留弹窗（预检/创建），可返回调整后重试
   */
  const confirmProdIfNeeded = async (): Promise<boolean> => {
    const isProd = /^prod/i.test(form.profile.trim());
    if (!isProd && form.action !== 'stop') {
      return true;
    }
    const serverName =
      props.servers.find((s) => String(s.id) === String(form.serverId))?.name ||
      '';
    return confirmByInput({
      title: t('deployList.prodConfirmTitle'),
      content: t(
        form.action === 'stop'
          ? 'deployList.stopConfirmContent'
          : 'deployList.prodConfirmContent',
        {
          server: serverName,
          count: form.serviceIds.length,
          action: form.action,
          tag: form.deployTag,
        }
      ),
      keyword: form.deployTag,
    });
  };

  /**
   * 确认部署：预检通过（点按钮或倒计时结束）与忽略预检警告继续共用入口。
   * 先停倒计时，二次确认通过后关弹窗提交
   */
  const onPreflightConfirm = async () => {
    stopPreflightTimer();
    if (!(await confirmProdIfNeeded())) {
      return;
    }
    preflightVisible.value = false;
    visible.value = false;
    await submitDeploy();
  };

  /**
   * 发起部署：校验通过后先预检；无论通过与否都展示预检结果，
   * 通过时 10s 倒计时自动部署（可点按钮提前），未通过项由用户决定是否继续
   */
  const onCreateSubmit = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return false;
    }
    if (staleTarget.value) {
      // 残留的部署目标（机器被删/禁用，或用途改成了仅构建）：后端同样按用途拒绝，
      // 在这里挡住避免走完预检与二次确认才收到报错
      Message.warning(targetStaleText.value);
      return false;
    }
    const result = await runPreflight();
    if (!result) {
      // 预检请求异常：不阻断部署（预检本身不应成为故障点），二次确认后直接提交
      if (await confirmProdIfNeeded()) {
        await submitDeploy();
      }
      return false;
    }
    preflightPassed.value = result.passed;
    preflightItems.value = result.items;
    preflightVisible.value = true;
    if (result.passed) {
      preflightCountdown.value = 10;
      stopPreflightTimer();
      preflightTimer = window.setInterval(() => {
        preflightCountdown.value -= 1;
        if (preflightCountdown.value <= 0) {
          // 到时自动部署；confirm 内部停表防重入
          onPreflightConfirm();
        }
      }, 1000);
    }
    return false;
  };

  // 倒计时未结束就离开页面：清掉定时器，避免卸载后意外触发部署
  onUnmounted(stopPreflightTimer);
</script>

<style scoped lang="less">
  .create-env-alert {
    margin-bottom: 16px;
  }

  .preflight-list {
    max-height: 360px;
    overflow: auto;

    .preflight-item {
      display: flex;
      gap: 8px;
      align-items: center;
      padding: 6px 0;
      font-size: 13px;
    }

    .preflight-dot {
      flex-shrink: 0;
      width: 8px;
      height: 8px;
      border-radius: 50%;

      &.pass {
        background-color: rgb(var(--green-6));
      }

      &.fail {
        background-color: rgb(var(--red-6));
      }
    }

    .preflight-label {
      flex-shrink: 0;
      min-width: 96px;
      color: var(--color-text-2);
    }

    .preflight-msg {
      flex: 1;
      color: var(--color-text-3);
      word-break: break-all;
    }
  }
</style>
