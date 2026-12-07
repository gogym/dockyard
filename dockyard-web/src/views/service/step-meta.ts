import type { PipelineStep, ServiceItem, StepType } from '@/api/service';

/**
 * 步骤元信息：步骤选择面板、列表摘要、配置弹窗说明块的统一数据源
 * <p>
 * 文案全部走 i18n：作用说明 serviceList.stepDesc_{type}，阶段 serviceList.stepStage_{stage}，
 * 执行位置 serviceList.stepLoc_{location}，前置条件 serviceList.stepRequires_{type}
 */

/** 步骤阶段：决定选择面板分组与标签配色 */
type StepStage = 'source' | 'build' | 'image' | 'deploy' | 'verify';

/**
 * 执行位置：
 * local-平台本机 build-构建机 target-目标服务器 both-构建机→目标服务器 dynamic-按步骤配置决定
 */
type StepLocation = 'local' | 'build' | 'target' | 'both' | 'dynamic';

interface StepMeta {
  type: StepType;
  stage: StepStage;
  location: StepLocation;
  /** Arco 图标组件名（main.ts 已全局注册 ArcoVueIcon，模板用 <component :is> 渲染） */
  icon: string;
}

/** 阶段展示顺序（选择面板分组顺序） */
export const STEP_STAGES: StepStage[] = [
  'source',
  'build',
  'image',
  'deploy',
  'verify',
];

/** 阶段标签配色（a-tag color） */
export const STAGE_COLOR: Record<StepStage, string> = {
  source: 'arcoblue',
  build: 'green',
  image: 'orange',
  deploy: 'purple',
  verify: 'cyan',
};

/** 执行位置标签配色 */
export const LOCATION_COLOR: Record<StepLocation, string> = {
  local: 'gray',
  build: 'green',
  target: 'purple',
  both: 'orange',
  dynamic: 'gray',
};

/**
 * 步骤类型元信息（同阶段内顺序即展示顺序，依据后端各步骤使用的 CommandRunner 确定执行位置）
 */
const STEP_META: StepMeta[] = [
  {
    type: 'git_checkout',
    stage: 'source',
    location: 'build',
    icon: 'icon-branch',
  },
  {
    type: 'docker_run',
    stage: 'build',
    location: 'build',
    icon: 'icon-code-block',
  },
  {
    type: 'docker_build',
    stage: 'build',
    location: 'build',
    icon: 'icon-layers',
  },
  {
    type: 'docker_login',
    stage: 'image',
    location: 'dynamic',
    icon: 'icon-lock',
  },
  {
    type: 'docker_push',
    stage: 'image',
    location: 'build',
    icon: 'icon-upload',
  },
  {
    type: 'image_transfer',
    stage: 'image',
    location: 'both',
    icon: 'icon-swap',
  },
  {
    type: 'deploy_files',
    stage: 'deploy',
    location: 'target',
    icon: 'icon-file',
  },
  {
    type: 'remote_script',
    stage: 'deploy',
    location: 'target',
    icon: 'icon-command',
  },
  {
    type: 'compose_deploy',
    stage: 'deploy',
    location: 'target',
    icon: 'icon-apps',
  },
  {
    type: 'health_check',
    stage: 'verify',
    location: 'target',
    icon: 'icon-heart',
  },
  { type: 'script', stage: 'verify', location: 'dynamic', icon: 'icon-code' },
];

/** 按阶段分组的步骤元信息 */
export const stepsOfStage = (stage: StepStage): StepMeta[] =>
  STEP_META.filter((meta) => meta.stage === stage);

export const stepMetaOf = (type: StepType): StepMeta | undefined =>
  STEP_META.find((meta) => meta.type === type);

/** 带前置条件的步骤类型（配置弹窗中提示依赖前序步骤） */
export const STEP_WITH_REQUIRES: StepType[] = [
  'docker_build',
  'docker_push',
  'image_transfer',
  'compose_deploy',
  'health_check',
];

/** 摘要片段：text 为原样展示的配置值，key 为由组件翻译的文案 */
interface SummaryPart {
  text?: string;
  key?: string;
  named?: Record<string, unknown>;
}

const text = (value: unknown): string =>
  typeof value === 'string' ? value.trim() : '';

/** 命令列表：编辑态 commandsText 优先，后端态 commands 数组兜底 */
const commandsOf = (config: Record<string, any>): string[] => {
  const raw =
    text(config.commandsText) ||
    (Array.isArray(config.commands) ? config.commands.join('\n') : '');
  return raw
    .split('\n')
    .map((line: string) => line.trim())
    .filter(Boolean);
};

/** 仓库地址精简：去掉协议与 .git 后缀，便于一行展示 */
const shortRepo = (url: string): string =>
  url
    .replace(/^https?:\/\//, '')
    .replace(/^git@/, '')
    .replace(/\.git$/, '');

const configured = (value: string): SummaryPart[] =>
  value ? [{ text: value }] : [];
const localized = (
  key: string,
  named?: Record<string, unknown>
): SummaryPart[] => [{ key, named }];

/**
 * 步骤配置摘要（列表第二行展示的关键信息，片段由组件逐项翻译后用 · 连接）
 */
export const stepSummaryParts = (step: PipelineStep): SummaryPart[] => {
  const c = step.config || {};
  switch (step.type) {
    case 'git_checkout':
      return [
        ...configured(text(c.branch)),
        ...configured(shortRepo(text(c.repoUrl))),
      ];
    case 'script': {
      const commands = commandsOf(c);
      return [
        ...localized(`serviceList.stepLoc_${text(c.where) || 'local'}`),
        ...configured(commands[0] || ''),
      ];
    }
    case 'docker_login': {
      // 登录范围决定实际执行位置（仅构建机 / 仅目标服务器 / 两者）
      const scopeLocation: Record<string, StepLocation> = {
        local: 'build',
        remote: 'target',
        both: 'both',
      };
      const loc = scopeLocation[text(c.scope)] || 'build';
      return [
        ...configured(text(c.registry)),
        ...localized(`serviceList.stepLoc_${loc}`),
      ];
    }
    case 'docker_build':
      return [
        ...configured(text(c.imageName)),
        ...(text(c.dockerfileMode) === 'inline'
          ? localized('serviceList.stepSummaryDockerfileInline')
          : []),
      ];
    case 'docker_push':
      return configured(text(c.imageName));
    case 'image_transfer':
      return [
        ...configured(text(c.imageName)),
        ...localized(
          text(c.transport) === 'stream'
            ? 'serviceList.stepTransportStream'
            : 'serviceList.stepTransportSftp'
        ),
      ];
    case 'docker_run': {
      if (text(c.mode) === 'host') {
        const ids = Array.isArray(c.toolchainIds) ? c.toolchainIds : [];
        return localized('serviceList.stepSummaryToolchains', {
          count: ids.length,
        });
      }
      const commands = commandsOf(c);
      return [
        ...configured(text(c.image)),
        ...(commands.length
          ? localized('serviceList.stepSummaryCommands', {
              count: commands.length,
            })
          : []),
      ];
    }
    case 'deploy_files': {
      // 文件随步骤下发，摘要里给出数量；已定义但未加文件时明确提示
      const files = Array.isArray(c.files) ? c.files : [];
      return [
        ...configured(text(c.deployDir)),
        ...(files.length
          ? localized('serviceList.stepSummaryFiles', { count: files.length })
          : localized('serviceList.stepSummaryNoFiles')),
      ];
    }
    case 'compose_deploy':
      return [
        ...configured(text(c.deployDir)),
        ...(c.skipPull === true
          ? localized('serviceList.stepSummarySkipPull')
          : []),
        ...(c.profileEnvFile === true
          ? localized('serviceList.stepSummaryProfileEnvFile')
          : []),
      ];
    case 'remote_script': {
      const commands = commandsOf(c);
      return [
        text(c.workDir)
          ? { text: text(c.workDir) }
          : { key: 'serviceList.stepSummaryDefaultDir' },
        ...(commands.length
          ? localized('serviceList.stepSummaryCommands', {
              count: commands.length,
            })
          : []),
      ];
    }
    case 'health_check':
      return configured(text(c.url));
    default:
      return [];
  }
};

/** 编排模板：空编排时一键生成，config 覆盖 defaultConfig 生成结果 */
export interface StepTemplateDef {
  /** 文案后缀：serviceList.template_{key} / serviceList.template_{key}Desc */
  key: string;
  steps: { type: StepType; config?: Record<string, unknown> }[];
}

/**
 * 内置场景模板（顺序即模板库展示顺序）
 * <p>
 * 只预填“不依赖环境”的默认值（如构建上下文 .、登录范围），
 * 仓库地址 / 凭据 / 镜像名 / 健康检查地址等由套用后的“补全信息”表单一次性收集
 */
export const STEP_TEMPLATES: StepTemplateDef[] = [
  {
    key: 'standard',
    steps: [
      { type: 'git_checkout' },
      { type: 'docker_run', config: { mode: 'host' } },
      { type: 'docker_build', config: { contextDir: '.' } },
      { type: 'docker_login', config: { scope: 'both' } },
      { type: 'docker_push' },
      { type: 'deploy_files' },
      { type: 'compose_deploy' },
      { type: 'health_check' },
    ],
  },
  {
    key: 'direct',
    steps: [
      { type: 'git_checkout' },
      { type: 'docker_run', config: { mode: 'host' } },
      { type: 'docker_build', config: { contextDir: '.' } },
      {
        type: 'image_transfer',
        config: { transport: 'stream', compress: true },
      },
      { type: 'deploy_files' },
      { type: 'compose_deploy', config: { skipPull: true } },
      { type: 'health_check' },
    ],
  },
  {
    key: 'buildOnly',
    steps: [
      { type: 'git_checkout' },
      { type: 'docker_run', config: { mode: 'host' } },
      { type: 'docker_build', config: { contextDir: '.' } },
      { type: 'docker_login', config: { scope: 'both' } },
      { type: 'docker_push' },
    ],
  },
  {
    key: 'redeploy',
    steps: [
      { type: 'docker_login', config: { scope: 'remote' } },
      { type: 'deploy_files' },
      { type: 'compose_deploy' },
      { type: 'health_check' },
    ],
  },
  {
    key: 'filesScript',
    steps: [
      { type: 'deploy_files' },
      { type: 'remote_script' },
      { type: 'health_check' },
    ],
  },
  {
    key: 'onboard',
    steps: [
      { type: 'git_checkout' },
      { type: 'deploy_files' },
      { type: 'compose_deploy' },
      { type: 'health_check' },
    ],
  },
];

/** 模板补全字段：kind 决定控件（credential 从凭据库里选） */
interface StepFillField {
  key: string;
  labelKey: string;
  kind: 'text' | 'textarea' | 'credential';
  placeholder?: string;
}

/** 镜像名占位符里的 tag 变量：用转义模板字符串拼出 ${DEPLOY_TAG}，避免 ESLint 误判为写法错误的模板字符串 */
const TAG_PLACEHOLDER = `\${DEPLOY_TAG}`;

/**
 * 各步骤类型的必填字段（与 list.vue 的 validateStep 保持一致）
 * <p>
 * toolchainIds 等多选/数组项仍由步骤配置弹窗处理，不列入模板补全
 */
const STEP_FILL_FIELDS: Partial<Record<StepType, StepFillField[]>> = {
  git_checkout: [
    {
      key: 'repoUrl',
      labelKey: 'serviceList.stepRepoUrl',
      kind: 'text',
      placeholder: 'https://github.com/org/repo.git',
    },
    {
      key: 'branch',
      labelKey: 'serviceList.stepBranch',
      kind: 'text',
      placeholder: 'main',
    },
    {
      key: 'workspace',
      labelKey: 'serviceList.stepWorkspace',
      kind: 'text',
      placeholder: '/data/build/dockyard',
    },
    {
      key: 'credential',
      labelKey: 'serviceList.stepCredential',
      kind: 'credential',
    },
  ],
  docker_run: [
    {
      key: 'image',
      labelKey: 'serviceList.stepBuildContainerImage',
      kind: 'text',
      placeholder: 'maven:3.9-eclipse-temurin-17',
    },
    {
      key: 'workspace',
      labelKey: 'serviceList.stepWorkspace',
      kind: 'text',
      placeholder: '/data/build/dockyard',
    },
    {
      key: 'commandsText',
      labelKey: 'serviceList.stepCommandsRun',
      kind: 'textarea',
      placeholder: 'mvn -B clean package -DskipTests',
    },
  ],
  docker_build: [
    {
      key: 'contextDir',
      labelKey: 'serviceList.stepContextDir',
      kind: 'text',
      placeholder: '.',
    },
    {
      key: 'imageName',
      labelKey: 'serviceList.stepImageName',
      kind: 'text',
      placeholder: `registry.local/dockyard/gateway:${TAG_PLACEHOLDER}`,
    },
  ],
  docker_login: [
    {
      key: 'registry',
      labelKey: 'serviceList.stepRegistry',
      kind: 'text',
      placeholder: 'registry.cn-hangzhou.aliyuncs.com',
    },
    {
      key: 'credential',
      labelKey: 'serviceList.stepCredential',
      kind: 'credential',
    },
  ],
  docker_push: [
    {
      key: 'imageName',
      labelKey: 'serviceList.stepImageName',
      kind: 'text',
      placeholder: `registry.local/dockyard/gateway:${TAG_PLACEHOLDER}`,
    },
  ],
  image_transfer: [
    {
      key: 'imageName',
      labelKey: 'serviceList.stepImageName',
      kind: 'text',
      placeholder: `dockyard/gateway:${TAG_PLACEHOLDER}`,
    },
  ],
  compose_deploy: [
    {
      key: 'deployDir',
      labelKey: 'serviceList.deployDir',
      kind: 'text',
      placeholder: '/opt/dockyard/gateway',
    },
  ],
  remote_script: [
    {
      key: 'commandsText',
      labelKey: 'serviceList.stepCommands',
      kind: 'textarea',
    },
  ],
  script: [
    {
      key: 'commandsText',
      labelKey: 'serviceList.stepCommands',
      kind: 'textarea',
    },
  ],
  health_check: [
    {
      key: 'url',
      labelKey: 'serviceList.healthCheckUrl',
      kind: 'text',
      placeholder: 'http://127.0.0.1:8080/actuator/health',
    },
  ],
  deploy_files: [],
};

/** 步骤需要补全的字段（docker_run 按构建方式取不同字段） */
export const fillFieldsOf = (step: PipelineStep): StepFillField[] => {
  const fields = STEP_FILL_FIELDS[step.type] || [];
  if (step.type !== 'docker_run') {
    return fields;
  }
  return text(step.config.mode) === 'host'
    ? fields.filter((field) => field.key !== 'image')
    : fields;
};

/**
 * 健康检查地址：取编排中首个 health_check 步骤
 * 服务级 healthCheckUrl 字段已废弃（仅老服务未编排时由后端合成步骤用），界面统一以步骤为准
 */
export const healthCheckUrlOf = (
  record: ServiceItem | null | undefined
): string => {
  const step = (record?.pipelineSteps || []).find(
    (item) => item.type === 'health_check'
  );
  const url = step?.config?.url;
  return typeof url === 'string' && url.trim() ? url : '';
};
