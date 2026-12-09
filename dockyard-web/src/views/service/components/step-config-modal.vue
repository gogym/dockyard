<template>
  <!-- 步骤配置弹窗：点击步骤或添加步骤后弹出 -->
  <a-modal
    v-model:visible="visible"
    :title="stepModalTitle"
    :width="600"
    :mask-closable="false"
    @before-ok="onStepModalOk"
  >
    <div v-if="cs" class="step-config">
      <!-- 说明块：作用 / 执行位置 / 前置条件 -->
      <div class="step-intro">
        <div class="step-intro-head">
          <component :is="currentStepMeta?.icon" class="step-intro-icon" />
          <span class="step-intro-name">{{
            t(`serviceList.stepType_${cs.type}`)
          }}</span>
          <a-tag
            size="small"
            :color="LOCATION_COLOR[currentStepMeta?.location || 'local']"
          >
            {{
              t(`serviceList.stepLoc_${currentStepMeta?.location || 'local'}`)
            }}
          </a-tag>
        </div>
        <div class="step-intro-desc">{{
          t(`serviceList.stepDesc_${cs.type}`)
        }}</div>
        <div
          v-if="STEP_WITH_REQUIRES.includes(cs.type)"
          class="step-intro-requires"
        >
          {{ t(`serviceList.stepRequires_${cs.type}`) }}
        </div>
      </div>

      <!-- 步骤名称：编排列表与部署日志展示用，可自定义以区分同类型的多套环境步骤 -->
      <a-form-item
        :label="t('serviceList.stepName')"
        required
        :help="t('serviceList.stepNameHint')"
      >
        <a-input
          v-model="cs.name"
          :max-length="STEP_NAME_MAX_LENGTH"
          allow-clear
          :placeholder="t('serviceList.stepNamePh')"
        />
      </a-form-item>

      <template v-if="cs.type === 'git_checkout'">
        <a-form-item :label="t('serviceList.stepRepoUrl')" required>
          <a-input
            v-model="cs.config.repoUrl"
            placeholder="https://github.com/org/repo.git"
          />
        </a-form-item>
        <a-form-item :label="t('serviceList.stepBranch')" required>
          <a-input v-model="cs.config.branch" placeholder="main" />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepWorkspace')"
          required
          :help="t('serviceList.stepPathPermHint')"
        >
          <a-input
            v-model="cs.config.workspace"
            :placeholder="t('serviceList.stepWorkspacePh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepCredential')"
          required
          :help="t('serviceList.stepCredentialHint')"
        >
          <a-select
            v-model="cs.config.credential"
            :placeholder="t('serviceList.stepCredentialPlaceholder')"
            allow-clear
          >
            <a-option
              v-for="item in credentialOptions"
              :key="item.name"
              :value="item.name"
            >
              {{ item.name }}（{{ item.type }}）
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepGitClean')"
          :help="t('serviceList.stepGitCleanHint')"
        >
          <a-switch v-model="cs.config.clean" />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'script'">
        <a-form-item
          :label="t('serviceList.stepWhere')"
          :help="t('serviceList.stepWhereHint')"
        >
          <a-radio-group v-model="cs.config.where">
            <a-radio value="local">{{
              t('serviceList.stepWhereLocal')
            }}</a-radio>
            <a-radio value="build">{{
              t('serviceList.stepWhereBuild')
            }}</a-radio>
            <a-radio value="target">{{
              t('serviceList.stepWhereTarget')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepCommands')"
          required
          :help="t('serviceList.stepCommandsHint')"
        >
          <a-textarea
            v-model="cs.config.commandsText"
            :auto-size="{ minRows: 4, maxRows: 12 }"
            :placeholder="'systemctl stop app\ncd /opt/app && ./deploy.sh'"
          />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'docker_login'">
        <a-form-item :label="t('serviceList.stepRegistry')" required>
          <a-input
            v-model="cs.config.registry"
            placeholder="registry.cn-hangzhou.aliyuncs.com"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepLoginScope')"
          :help="t('serviceList.stepLoginScopeHint')"
        >
          <a-radio-group v-model="cs.config.scope">
            <a-radio value="local">{{
              t('serviceList.stepLoginScopeLocal')
            }}</a-radio>
            <a-radio value="remote">{{
              t('serviceList.stepLoginScopeRemote')
            }}</a-radio>
            <a-radio value="both">{{
              t('serviceList.stepLoginScopeBoth')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepCredential')"
          required
          :help="t('serviceList.stepCredentialHint')"
        >
          <a-select
            v-model="cs.config.credential"
            :placeholder="t('serviceList.stepCredentialPlaceholder')"
            allow-clear
          >
            <a-option
              v-for="item in credentialOptions"
              :key="item.name"
              :value="item.name"
            >
              {{ item.name }}（{{ item.type }}）
            </a-option>
          </a-select>
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'docker_build'">
        <a-form-item
          :label="t('serviceList.stepContextDir')"
          required
          :help="t('serviceList.stepPathPermHint')"
        >
          <a-input
            v-model="cs.config.contextDir"
            :placeholder="t('serviceList.stepWorkspacePh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepDockerfileMode')"
          :help="t('serviceList.stepDockerfileModeHint')"
        >
          <a-radio-group v-model="cs.config.dockerfileMode">
            <a-radio value="path">{{
              t('serviceList.stepDockerfileModePath')
            }}</a-radio>
            <a-radio value="inline">{{
              t('serviceList.stepDockerfileModeInline')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item
          v-if="cs.config.dockerfileMode === 'inline'"
          :label="t('serviceList.stepDockerfileContent')"
          required
        >
          <template #help>
            <div>{{ t('serviceList.stepDockerfileInlineHint') }}</div>
            <div>{{ t('serviceList.stepImageHint') }}</div>
          </template>
          <a-textarea
            v-model="cs.config.dockerfileContent"
            :auto-size="{ minRows: 8, maxRows: 20 }"
            :placeholder="'FROM eclipse-temurin:21-jre\nCOPY app.jar /app/app.jar\nEXPOSE 8080'"
          />
        </a-form-item>
        <a-form-item v-else :label="t('serviceList.stepDockerfile')">
          <a-input v-model="cs.config.dockerfile" placeholder="Dockerfile" />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepImageName')"
          required
          :help="t('serviceList.stepImageHint')"
        >
          <a-input
            v-model="cs.config.imageName"
            placeholder="registry.local/dockyard/gateway:${DEPLOY_TAG}"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepBuildArgs')"
          :help="t('serviceList.stepBuildArgsHint')"
        >
          <div class="buildargs-editor">
            <div
              v-for="(row, i) in buildArgsRows"
              :key="i"
              class="buildarg-row"
            >
              <a-input
                v-model="row.key"
                :max-length="64"
                placeholder="KEY"
                style="width: 180px"
              />
              <a-input
                v-model="row.value"
                :max-length="200"
                placeholder="VALUE"
                style="flex: 1"
              />
              <a-button
                size="mini"
                type="text"
                status="danger"
                @click="removeBuildArg(i)"
              >
                <template #icon><icon-delete /></template>
              </a-button>
            </div>
            <a-button size="small" type="outline" @click="addBuildArg">
              <template #icon><icon-plus /></template>
              {{ t('serviceList.stepBuildArgsAdd') }}
            </a-button>
          </div>
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'docker_push'">
        <a-form-item
          :label="t('serviceList.stepImageName')"
          required
          :help="t('serviceList.stepImageHint')"
        >
          <a-input
            v-model="cs.config.imageName"
            placeholder="registry.local/dockyard/gateway:${DEPLOY_TAG}"
          />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'docker_run'">
        <a-form-item :label="t('serviceList.stepBuildMode')" required>
          <a-radio-group v-model="cs.config.mode">
            <a-radio value="container">{{
              t('serviceList.stepBuildModeContainer')
            }}</a-radio>
            <a-radio value="host">{{
              t('serviceList.stepBuildModeHost')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item
          v-if="cs.config.mode === 'host'"
          :label="t('serviceList.stepToolchains')"
          required
          :help="t('serviceList.stepToolchainsHint')"
        >
          <a-select
            v-model="cs.config.toolchainIds"
            :placeholder="t('serviceList.stepToolchainsPlaceholder')"
            multiple
            allow-clear
          >
            <a-option
              v-for="item in hostToolchainOptions"
              :key="item.id"
              :value="item.id"
            >
              {{ item.name }}（{{
                t(
                  `toolchainList.type${item.type
                    .charAt(0)
                    .toUpperCase()}${item.type.slice(1)}`
                )
              }}）
            </a-option>
          </a-select>
          <a-alert
            v-if="!hostToolchainOptions.length"
            type="warning"
            class="toolchain-alert"
          >
            {{
              toolchainMachineMissing
                ? t('serviceList.stepToolchainsMachineMissing')
                : t('serviceList.stepToolchainsEmptyHint')
            }}
          </a-alert>
          <div class="toolchain-scope">
            {{
              t('serviceList.stepToolchainsScope', {
                machine: toolchainScopeMachine,
              })
            }}
          </div>
          <a-alert
            v-if="staleToolchainCount"
            type="warning"
            class="toolchain-alert"
          >
            {{
              t('serviceList.stepToolchainsStale', {
                count: staleToolchainCount,
              })
            }}
          </a-alert>
        </a-form-item>
        <a-form-item v-else :label="t('serviceList.stepImage')" required>
          <template #help>
            <div>{{ t('serviceList.stepImageInputHint') }}</div>
            <div>{{ t('serviceList.stepDockerRunHint') }}</div>
          </template>
          <a-select
            v-model="cs.config.image"
            allow-create
            allow-search
            :placeholder="t('serviceList.stepImagePh')"
          >
            <a-optgroup
              v-for="group in BUILD_IMAGE_PRESETS"
              :key="group.label"
              :label="group.label"
            >
              <a-option
                v-for="img in group.options"
                :key="img"
                :value="img"
                :label="img"
              />
            </a-optgroup>
          </a-select>
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepWorkspace')"
          required
          :help="t('serviceList.stepWorkspaceHostHint')"
        >
          <a-input
            v-model="cs.config.workspace"
            :placeholder="t('serviceList.stepWorkspacePh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepCommandsRun')"
          required
          :help="t('serviceList.stepCommandsRunHint')"
        >
          <a-textarea
            v-model="cs.config.commandsText"
            :auto-size="{ minRows: 3, maxRows: 10 }"
            placeholder="mvn -B clean package -DskipTests"
          />
        </a-form-item>
        <a-form-item
          v-if="cs.config.mode !== 'host'"
          :label="t('serviceList.stepEnvs')"
          :help="t('serviceList.stepEnvsHint')"
        >
          <a-textarea
            v-model="cs.config.envsText"
            :auto-size="{ minRows: 2, maxRows: 8 }"
            placeholder="NODE_ENV=production"
          />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'deploy_files'">
        <a-form-item
          :label="t('serviceList.stepDeployDirOverride')"
          :help="t('serviceList.stepDeployDirOverrideHint')"
        >
          <a-input
            v-model="cs.config.deployDir"
            :placeholder="t('serviceList.stepDeployDirPh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.deployFilesSection')"
          required
          :help="t('serviceList.deployFilesHint')"
        >
          <div class="deploy-files-editor">
            <div
              v-for="(file, idx) in stepFiles"
              :key="idx"
              class="deploy-file-row"
            >
              <a-input
                v-model="file.path"
                :max-length="255"
                :placeholder="t('serviceList.deployFilePathPh')"
                style="flex: 1"
              />
              <a-select v-model="file.mode" style="width: 92px">
                <a-option value="644">644</a-option>
                <a-option value="755">755</a-option>
              </a-select>
              <a-button
                size="mini"
                type="text"
                @click="fileEditorRef?.open(idx)"
              >
                {{ t('serviceList.deployFileEdit') }}
              </a-button>
              <a-button
                size="mini"
                type="text"
                status="danger"
                @click="removeDeployFile(idx)"
              >
                <template #icon><icon-delete /></template>
              </a-button>
            </div>
            <div v-if="!stepFiles.length" class="deploy-files-empty">
              {{ t('serviceList.deployFilesEmpty') }}
            </div>
            <a-space>
              <a-button
                size="small"
                type="outline"
                @click="fileEditorRef?.open(-1)"
              >
                <template #icon><icon-plus /></template>
                {{ t('serviceList.deployFileAdd') }}
              </a-button>
              <a-button
                size="small"
                type="outline"
                @click="fileEditorRef?.triggerImport()"
              >
                {{ t('serviceList.deployFileImport') }}
              </a-button>
            </a-space>
          </div>
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'remote_script'">
        <a-form-item
          :label="t('serviceList.stepWorkDir')"
          :help="t('serviceList.stepWorkDirHint')"
        >
          <a-input
            v-model="cs.config.workDir"
            :placeholder="t('serviceList.stepDeployDirPh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepCommands')"
          required
          :help="t('serviceList.stepRemoteCommandsHint')"
        >
          <a-textarea
            v-model="cs.config.commandsText"
            :auto-size="{ minRows: 6, maxRows: 16 }"
            placeholder="bash deploy-from-registry.sh --tag ${DEPLOY_TAG}"
          />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'image_transfer'">
        <a-form-item
          :label="t('serviceList.stepImageName')"
          required
          :help="t('serviceList.stepTransferHint')"
        >
          <a-input
            v-model="cs.config.imageName"
            placeholder="registry.local/dockyard/gateway:${DEPLOY_TAG}"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepTransferTransport')"
          :help="t('serviceList.stepTransportHint')"
        >
          <a-radio-group v-model="cs.config.transport">
            <a-radio value="sftp">{{
              t('serviceList.stepTransportSftp')
            }}</a-radio>
            <a-radio value="stream">{{
              t('serviceList.stepTransportStream')
            }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item :label="t('serviceList.stepTransferCompress')">
          <a-switch v-model="cs.config.compress" />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'compose_deploy'">
        <a-form-item
          :label="t('serviceList.deployDir')"
          required
          :help="t('serviceList.stepPathPermHint')"
        >
          <a-input
            v-model="cs.config.deployDir"
            :placeholder="t('serviceList.stepDeployDirPh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepSkipPull')"
          :help="t('serviceList.stepSkipPullHint')"
        >
          <a-switch v-model="cs.config.skipPull" />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepProfileEnvFile')"
          :help="t('serviceList.stepProfileEnvFileHint')"
        >
          <a-switch v-model="cs.config.profileEnvFile" />
        </a-form-item>
      </template>

      <template v-else-if="cs.type === 'health_check'">
        <a-form-item :label="t('serviceList.healthCheckUrl')" required>
          <a-input
            v-model="cs.config.url"
            placeholder="http://localhost:6688/actuator/health"
          />
        </a-form-item>
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item :label="t('serviceList.healthTimeout')">
              <a-input-number
                v-model="cs.config.timeoutSeconds"
                :min="10"
                :max="3600"
                style="width: 100%"
              />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="t('serviceList.healthInterval')">
              <a-input-number
                v-model="cs.config.intervalSeconds"
                :min="2"
                :max="120"
                style="width: 100%"
              />
            </a-form-item>
          </a-col>
        </a-row>
      </template>

      <!-- 高级选项：各步骤类型通用（条件执行 / 失败容忍 / 人工确认卡点 / 超时与重试） -->
      <div class="step-advanced">
        <div class="step-advanced-title">{{
          t('serviceList.stepAdvanced')
        }}</div>
        <a-form-item
          :label="t('serviceList.stepCondition')"
          :help="t('serviceList.stepConditionHint')"
        >
          <a-input
            v-model="cs.condition"
            :max-length="200"
            allow-clear
            :placeholder="t('serviceList.stepConditionPh')"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepContinueOnError')"
          :help="t('serviceList.stepContinueOnErrorHint')"
        >
          <a-switch v-model="cs.continueOnError" />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepManualConfirm')"
          :help="t('serviceList.stepManualConfirmHint')"
        >
          <a-switch v-model="cs.manualConfirm" />
        </a-form-item>
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item
              :label="t('serviceList.stepTimeout')"
              :help="t('serviceList.stepTimeoutHint')"
            >
              <a-input-number
                v-model="cs.timeoutSeconds"
                :min="10"
                :max="7200"
                style="width: 100%"
              />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item
              :label="t('serviceList.stepRetryCount')"
              :help="t('serviceList.stepRetryCountHint')"
            >
              <a-input-number
                v-model="cs.retryCount"
                :min="0"
                :max="10"
                style="width: 100%"
              />
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item
          v-if="(cs.retryCount || 0) > 0"
          :label="t('serviceList.stepRetryInterval')"
          :help="t('serviceList.stepRetryIntervalHint')"
        >
          <a-input-number
            v-model="cs.retryIntervalSeconds"
            :min="1"
            :max="600"
            style="width: 100%"
          />
        </a-form-item>
        <a-form-item
          :label="t('serviceList.stepParallelGroup')"
          :help="t('serviceList.stepParallelGroupHint')"
        >
          <a-input-number
            v-model="cs.parallelGroup"
            :min="0"
            :max="99"
            style="width: 100%"
          />
        </a-form-item>
      </div>
    </div>
  </a-modal>

  <!-- 部署文件内容编辑弹窗（deploy_files 步骤专用） -->
  <StepFileEditor ref="fileEditorRef" :files="stepFiles" />
</template>

<script setup lang="ts">
  import { computed, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import type { CredentialItem } from '@/api/credential';
  import type { ToolchainItem } from '@/api/toolchain';
  import type { PipelineStep } from '@/api/service';
  import type { Id } from '@/api/id';
  import { LOCATION_COLOR, STEP_WITH_REQUIRES, stepMetaOf } from '../step-meta';
  import {
    STEP_NAME_MAX_LENGTH,
    filesOfStep,
    validateStep,
    validateStepName,
  } from '../composables/use-pipeline-steps';
  import StepFileEditor from './step-file-editor.vue';

  const { t } = useI18n();

  /**
   * 容器构建常用官方工具镜像预设：按语言/构建工具分组，
   * 下拉可直接选，也可通过 allow-create 输入自定义镜像
   */
  const BUILD_IMAGE_PRESETS: { label: string; options: string[] }[] = [
    {
      label: 'Java (Maven)',
      options: [
        'maven:3.9-eclipse-temurin-21',
        'maven:3.9-eclipse-temurin-17',
        'maven:3.9-eclipse-temurin-11',
        'maven:3.8-openjdk-8',
      ],
    },
    {
      label: 'Java (Gradle)',
      options: ['gradle:8-jdk21', 'gradle:8-jdk17', 'gradle:7-jdk11'],
    },
    {
      label: 'Node.js',
      options: ['node:22-alpine', 'node:20-alpine', 'node:18-alpine', 'node:22'],
    },
    {
      label: 'Python',
      options: ['python:3.12-slim', 'python:3.11-slim', 'python:3.10-slim'],
    },
    {
      label: 'Go',
      options: ['golang:1.23-alpine', 'golang:1.22-alpine', 'golang:1.21-alpine'],
    },
    {
      label: '.NET',
      options: [
        'mcr.microsoft.com/dotnet/sdk:8.0',
        'mcr.microsoft.com/dotnet/sdk:6.0',
      ],
    },
  ];

  const props = defineProps<{
    visible: boolean;
    /** 当前编辑的步骤对象（form.pipelineSteps 内的引用，配置实时写回） */
    step: PipelineStep | null;
    /** 整套编排：名称查重时比对其它步骤（同一编排内不允许重名） */
    steps?: PipelineStep[];
    /** 步骤下标（标题展示用） */
    stepIndex: number;
    /** 凭据下拉 */
    credentialOptions: CredentialItem[];
    /** 与执行机器匹配的工具链下拉 */
    hostToolchainOptions: ToolchainItem[];
    /** 工具链下拉限定机器的展示名 */
    toolchainScopeMachine: string;
    /** 构建机是否已失效（被删除/禁用）：工具链下拉为空时区分提示文案 */
    toolchainMachineMissing?: boolean;
  }>();

  const emit = defineEmits<{ (e: 'update:visible', value: boolean): void }>();

  // 步骤别名：模板经由别名读写嵌套配置，实时同步到父组件编排
  const cs = computed(() => props.step);

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  /** 当前步骤的类型元信息（说明块、执行位置徽标取此数据） */
  const currentStepMeta = computed(() =>
    cs.value ? stepMetaOf(cs.value.type) : undefined
  );

  /** 已选工具链中不属于当前执行机器的项（切换构建机后常见，后端会跳过不注入） */
  const staleToolchainCount = computed(() => {
    if (!cs.value || cs.value.type !== 'docker_run') {
      return 0;
    }
    const ids = Array.isArray(cs.value.config.toolchainIds)
      ? (cs.value.config.toolchainIds as Id[])
      : [];
    // 步骤配置里的 toolchainIds 来自库中 JSON（可能是数字），下拉选项 ID 是雪花字符串，按字符串比对
    const available = new Set(
      props.hostToolchainOptions.map((item) => String(item.id))
    );
    return ids.filter((id) => !available.has(String(id))).length;
  });

  /** 当前步骤的部署文件列表（与 config.files 同一数组引用） */
  const stepFiles = computed(() => filesOfStep(cs.value));

  const fileEditorRef = ref<InstanceType<typeof StepFileEditor>>();

  const removeDeployFile = (idx: number) => {
    stepFiles.value.splice(idx, 1);
  };

  /** docker_build 构建参数编辑行（旧数据无 buildArgs 时返回空数组） */
  const getBuildArgs = (): { key: string; value: string }[] => {
    const step = cs.value;
    if (!step || !Array.isArray(step.config.buildArgs)) {
      return [];
    }
    return step.config.buildArgs as { key: string; value: string }[];
  };
  const addBuildArg = () => {
    getBuildArgs().push({ key: '', value: '' });
  };
  const removeBuildArg = (idx: number) => {
    getBuildArgs().splice(idx, 1);
  };
  const buildArgsRows = computed(() =>
    cs.value?.type === 'docker_build' ? getBuildArgs() : []
  );

  /** 步骤配置弹窗标题（含步骤序号与名称） */
  const stepModalTitle = computed(() => {
    const step = cs.value;
    if (!step) {
      return t('serviceList.stepEditTitle');
    }
    const name = step.name || t('serviceList.stepUnnamed');
    return `${t('serviceList.stepEditTitle')}：${props.stepIndex + 1}. ${name}`;
  });

  /** 步骤弹窗确认：先校验名称，再校验当前步骤配置，不通过则阻止关闭 */
  const onStepModalOk = () => {
    if (!cs.value) {
      return true;
    }
    const nameError = validateStepName(cs.value, props.steps || [], t);
    if (nameError) {
      Message.error(nameError);
      return false;
    }
    const error = validateStep(cs.value, t);
    if (error) {
      Message.error(error);
      return false;
    }
    return true;
  };
</script>

<style scoped lang="less">
  // 步骤配置弹窗顶部说明块：作用 / 执行位置 / 前置条件
  .step-intro {
    margin-bottom: 16px;
    padding: 10px 12px;
    background-color: var(--color-fill-1);
    border-left: 3px solid rgb(var(--arcoblue-6));
    border-radius: 6px;
  }

  .step-intro-head {
    display: flex;
    gap: 8px;
    align-items: center;
  }

  .step-intro-icon {
    flex-shrink: 0;
    color: rgb(var(--arcoblue-6));
  }

  .step-intro-name {
    color: var(--color-text-1);
    font-weight: 600;
    font-size: 13px;
  }

  .step-intro-desc {
    margin-top: 6px;
    color: var(--color-text-2);
    font-size: 12px;
    line-height: 1.6;
  }

  .step-intro-requires {
    margin-top: 6px;
    color: rgb(var(--orange-6));
    font-size: 12px;
    line-height: 1.6;
  }

  // 步骤配置弹窗内容
  .step-config {
    padding: 0 2px;
  }

  // 步骤高级选项：条件执行 / 失败容忍 / 人工确认卡点 / 超时与重试（各步骤类型通用）
  .step-advanced {
    margin-top: 8px;
    padding-top: 12px;
    border-top: 1px dashed var(--color-border-2);

    .step-advanced-title {
      margin-bottom: 12px;
      color: var(--color-text-2);
      font-weight: 500;
      font-size: 13px;
    }
  }

  // 宿主机工具链下拉下方：限定机器提示 + 与机器不匹配警告
  .toolchain-scope {
    margin-top: 4px;
    color: var(--color-text-3);
    font-size: 12px;
  }

  .toolchain-alert {
    margin-top: 8px;
  }

  .deploy-files-editor {
    width: 100%;

    .deploy-file-row {
      display: flex;
      gap: 8px;
      align-items: center;
      margin-bottom: 8px;
    }

    .deploy-files-empty {
      margin-bottom: 8px;
      padding: 12px;
      color: var(--color-text-3);
      font-size: 12px;
      text-align: center;
      border: 1px dashed var(--color-border-2);
      border-radius: 4px;
    }
  }

  .buildargs-editor {
    width: 100%;

    .buildarg-row {
      display: flex;
      gap: 8px;
      align-items: center;
      margin-bottom: 8px;
    }
  }
</style>
