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
      <!-- Profile：候选来自服务环境配置与编排内注入的 .env.<profile> 文件，也可手输（与后端 profile 格式校验一致） -->
      <a-form-item
        field="profile"
        :label="t('deployList.profile')"
        :help="t('deployList.profileHint')"
      >
        <a-select
          v-model="form.profile"
          allow-create
          allow-search
          allow-clear
          :loading="profileLoading"
          :placeholder="t('deployList.profilePlaceholder')"
        >
          <a-optgroup
            v-if="envProfileOptions.length"
            :label="t('deployList.profileGroupEnvConfig')"
          >
            <a-option
              v-for="item in envProfileOptions"
              :key="`env-${item.profile}`"
              :value="item.profile"
              :label="item.profile"
            >
              {{ item.profile }}（{{ item.envNames }}）
            </a-option>
          </a-optgroup>
          <a-optgroup
            v-if="fileProfileOptions.length"
            :label="t('deployList.profileGroupFiles')"
          >
            <a-option
              v-for="name in fileProfileOptions"
              :key="`file-${name}`"
              :value="name"
              :label="name"
            >
              .env.{{ name }}
            </a-option>
          </a-optgroup>
        </a-select>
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
  import { type EnvInfo, listServiceEnvConfig } from '@/api/env';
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

  // ---------- Profile 候选（服务环境配置 + 编排内下发的 .env.<profile> 文件） ----------
  /** 与后端 DeployTaskCreateReq 保持一致：字母/数字/点/下划线/连字符，最长 32 */
  const PROFILE_PATTERN = /^[a-zA-Z0-9._-]{1,32}$/;
  /** 从文件名取 profile（只看基名，兼容 conf/.env.prod 这类相对路径） */
  const ENV_FILE_PATTERN = /^\.env\.([a-zA-Z0-9._-]+)$/;
  /** 多选服务时逐个查环境配置，超出上限不再请求（候选不全时可下拉手输） */
  const PROFILE_QUERY_LIMIT = 10;

  const profileLoading = ref(false);
  const envProfileRecords = ref<{ profile: string; envName: string }[]>([]);
  let profileSeq = 0;

  /** 拉取所选服务的环境配置，收集其中维护的 Profile（失败静默，不阻断下拉手输） */
  const loadProfileOptions = async () => {
    const seq = ++profileSeq;
    envProfileRecords.value = [];
    const ids = form.serviceIds.slice(0, PROFILE_QUERY_LIMIT);
    if (!ids.length) {
      return;
    }
    profileLoading.value = true;
    try {
      const results = await Promise.allSettled(
        ids.map((id) =>
          listServiceEnvConfig(id, { customConfig: { showError: false } })
        )
      );
      // 连续切换服务时丢弃旧响应，避免后到的结果覆盖前一次选择
      if (seq !== profileSeq) {
        return;
      }
      const records: { profile: string; envName: string }[] = [];
      results.forEach((res) => {
        if (res.status !== 'fulfilled') {
          return;
        }
        (res.value.data || []).forEach((item) => {
          const profile = String(item.profile || '').trim();
          const envName = String(item.envName || item.envCode || '').trim();
          if (
            profile &&
            !records.some((r) => r.profile === profile && r.envName === envName)
          ) {
            records.push({ profile, envName });
          }
        });
      });
      envProfileRecords.value = records;
    } finally {
      if (seq === profileSeq) {
        profileLoading.value = false;
      }
    }
  };

  /** 环境配置候选：同一 Profile 合并所属环境名，多环境下能辨认出它给谁用 */
  const envProfileOptions = computed(() => {
    const merged = new Map<string, string[]>();
    envProfileRecords.value.forEach(({ profile, envName }) => {
      const names = merged.get(profile) || [];
      if (envName && !names.includes(envName)) {
        names.push(envName);
      }
      merged.set(profile, names);
    });
    return Array.from(merged, ([profile, names]) => ({
      profile,
      envNames: names.join('、'),
    }));
  });

  /** 编排候选：所选服务「下发部署文件」步骤（含旧服务级文件）里的 .env.<profile> */
  const fileProfileOptions = computed(() => {
    const listed = new Set(envProfileOptions.value.map((item) => item.profile));
    const names = new Set<string>();
    props.services
      .filter((svc) =>
        form.serviceIds.some((id) => String(id) === String(svc.id))
      )
      .forEach((svc) => {
        const paths: string[] = [];
        (svc.pipelineSteps || []).forEach((step) => {
          if (
            step.type === 'deploy_files' &&
            Array.isArray(step.config?.files)
          ) {
            (step.config.files as { path?: string }[]).forEach((file) =>
              paths.push(String(file?.path || ''))
            );
          }
        });
        (svc.deployFiles || []).forEach((file) =>
          paths.push(String(file.path || ''))
        );
        paths.forEach((path) => {
          const matched = ENV_FILE_PATTERN.exec(
            path.split(/[\\/]/).pop() || ''
          );
          if (matched && !listed.has(matched[1])) {
            names.add(matched[1]);
          }
        });
      });
    return Array.from(names);
  });

  /** 换服务就重查候选（按 id 串比对，只替换一个服务、数量不变时也要重查） */
  watch(
    () => form.serviceIds.map((id) => String(id)).join(','),
    () => {
      loadProfileOptions();
    }
  );

  /** 归一后的 Profile：allow-clear 会把 v-model 置为 undefined，统一按空串处理 */
  const profileValue = computed(() => String(form.profile || '').trim());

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
      // 作废上一次弹窗的在途候选请求，避开旧响应回填到新表单
      profileSeq += 1;
      profileLoading.value = false;
      envProfileRecords.value = [];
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
        profile: profileValue.value || undefined,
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
    const isProd = /^prod/i.test(profileValue.value);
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
    // 下拉手输的 Profile 先按后端口径校验，避免走完预检与二次确认才收到 400
    if (profileValue.value && !PROFILE_PATTERN.test(profileValue.value)) {
      Message.warning(t('deployList.profileInvalid'));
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

    // 预检项可能返回多行排障说明（如 Docker 引擎不可达的原因与修法），顶端对齐让状态点落在首行
    .preflight-item {
      display: flex;
      gap: 8px;
      align-items: flex-start;
      padding: 6px 0;
      font-size: 13px;
      line-height: 20px;
    }

    .preflight-dot {
      flex-shrink: 0;
      width: 8px;
      height: 8px;
      margin-top: 6px;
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
