import {
  STEP_TYPES,
  type DeployFileDef,
  type PipelineStep,
  type StepType,
} from '@/api/service';
import type { Id } from '@/api/id';

/**
 * 步骤级纯逻辑：默认配置、校验、编辑态/后端态互转、部署文件白名单
 * <p>
 * 列表页（编排 shell）、步骤配置弹窗、部署文件编辑弹窗共用，保持与后端合成/校验规则一致
 */

/**
 * 翻译函数类型（vue-i18n 未直接导出可用别名，按实际调用面收敛：普通 key + 命名插值）
 */
export type TranslateFunction = (
  key: string,
  named?: Record<string, unknown>
) => string;

/** 健康检查默认超时（秒），仅用于新建步骤的初始值，后续以步骤配置为准 */
const HEALTH_TIMEOUT_DEFAULT = 300;
/** 健康检查默认轮询间隔（秒） */
const HEALTH_INTERVAL_DEFAULT = 10;

/** 新增步骤的默认配置 */
export const defaultConfig = (
  type: StepType,
  opts: { deployDir?: string } = {}
): Record<string, unknown> => {
  switch (type) {
    case 'git_checkout':
      return {
        repoUrl: '',
        branch: 'main',
        workspace: '',
        credential: '',
        clean: false,
      };
    case 'script':
      return { commandsText: 'echo hello', where: 'local' };
    case 'docker_login':
      return { registry: '', scope: 'local', credential: '' };
    case 'docker_build':
      return {
        contextDir: '',
        dockerfileMode: 'path',
        dockerfile: '',
        dockerfileContent: '',
        imageName: '',
        buildArgs: [] as { key: string; value: string }[],
      };
    case 'docker_push':
      return { imageName: '' };
    case 'docker_run':
      // 默认走构建机本地工具链（不依赖构建容器镜像），需要容器构建时再切换
      return {
        mode: 'host',
        image: '',
        workspace: '',
        commandsText: '',
        envsText: '',
        toolchainIds: [] as Id[],
      };
    case 'deploy_files':
      // 部署文件随步骤存储（同一个服务的不同步骤可下发不同文件）
      return { deployDir: '', files: [] as DeployFileDef[] };
    case 'remote_script':
      return { workDir: opts.deployDir || '', commandsText: '' };
    case 'image_transfer':
      return { imageName: '', transport: 'sftp', compress: true };
    case 'compose_deploy':
      return {
        deployDir: opts.deployDir || '',
        skipPull: false,
        profileEnvFile: false,
      };
    case 'health_check':
      return {
        url: '',
        timeoutSeconds: HEALTH_TIMEOUT_DEFAULT,
        intervalSeconds: HEALTH_INTERVAL_DEFAULT,
      };
    default:
      return {};
  }
};

/** 部署文件路径白名单（与后端 DeployFileDef.validate 一致） */
export const DEPLOY_FILE_PATH_PATTERN = /^[A-Za-z0-9._/-]+$/;

/** 取某个步骤的部署文件列表（非 deploy_files 步骤返回空数组） */
export const filesOfStep = (
  step: PipelineStep | null | undefined
): DeployFileDef[] =>
  step && step.type === 'deploy_files' && Array.isArray(step.config.files)
    ? step.config.files
    : [];

/**
 * 部署文件路径校验：相对部署目录、禁止绝对路径与 ../ 越级、同一列表内不可重复
 * @returns 错误文案（null=通过）
 */
export const validateDeployFilePath = (
  path: string,
  files: DeployFileDef[],
  t: TranslateFunction,
  ignoreIndex = -1
): string | null => {
  const value = (path || '').trim();
  if (!value) {
    return t('serviceList.deployFilePathRequired');
  }
  if (
    value.startsWith('/') ||
    value.includes('..') ||
    !DEPLOY_FILE_PATH_PATTERN.test(value)
  ) {
    return t('serviceList.deployFilePathInvalid');
  }
  const duplicated = files.some(
    (file, idx) => idx !== ignoreIndex && file.path.trim() === value
  );
  return duplicated ? t('serviceList.deployFilePathDuplicate') : null;
};

/**
 * 旧数据迁移：服务级 deployFiles 一次性带入首个未配置文件的「下发部署文件」步骤
 * （文件改为步骤级存储后，服务级字段仅作为历史数据的兼容来源）
 */
export const migrateServiceFiles = (
  steps: PipelineStep[],
  serviceFiles: DeployFileDef[]
): PipelineStep[] => {
  if (!serviceFiles.length) {
    return steps;
  }
  const target = steps.find(
    (step) => step.type === 'deploy_files' && filesOfStep(step).length === 0
  );
  if (target) {
    target.config.files = serviceFiles.map((file) => ({ ...file }));
  }
  return steps;
};

/**
 * 步骤配置校验，返回错误文案（null=通过）
 */
export const validateStep = (
  step: PipelineStep,
  t: TranslateFunction
): string | null => {
  const c = step.config;
  const requireText = (value: unknown, label: string) =>
    typeof value === 'string' && value.trim()
      ? null
      : t('serviceList.stepFieldRequired', { field: label });
  switch (step.type) {
    case 'git_checkout':
      return (
        requireText(c.repoUrl, t('serviceList.stepRepoUrl')) ||
        requireText(c.branch, t('serviceList.stepBranch')) ||
        requireText(c.workspace, t('serviceList.stepWorkspace')) ||
        requireText(c.credential, t('serviceList.stepCredential'))
      );
    case 'script': {
      const commands = String(c.commandsText || '')
        .split('\n')
        .map((line: string) => line.trim())
        .filter(Boolean);
      if (commands.length === 0) {
        return t('serviceList.stepCommandsRequired');
      }
      return null;
    }
    case 'docker_login':
      return (
        requireText(c.registry, t('serviceList.stepRegistry')) ||
        requireText(c.credential, t('serviceList.stepCredential'))
      );
    case 'docker_run':
      if (c.mode === 'host') {
        const ids = Array.isArray(c.toolchainIds) ? c.toolchainIds : [];
        return (
          requireText(c.workspace, t('serviceList.stepWorkspace')) ||
          requireText(c.commandsText, t('serviceList.stepCommandsRun')) ||
          (ids.length ? null : t('serviceList.stepToolchainRequired'))
        );
      }
      return (
        requireText(c.image, t('serviceList.stepImage')) ||
        requireText(c.workspace, t('serviceList.stepWorkspace')) ||
        requireText(c.commandsText, t('serviceList.stepCommandsRun'))
      );
    case 'docker_build':
      return (
        requireText(c.contextDir, t('serviceList.stepContextDir')) ||
        (c.dockerfileMode === 'inline'
          ? requireText(
              c.dockerfileContent,
              t('serviceList.stepDockerfileContent')
            )
          : null) ||
        requireText(c.imageName, t('serviceList.stepImageName'))
      );
    case 'docker_push':
      return requireText(c.imageName, t('serviceList.stepImageName'));
    case 'deploy_files': {
      const deployDir = String(c.deployDir || '').trim();
      if (deployDir && !deployDir.startsWith('/')) {
        return t('serviceList.stepDeployDirInvalid');
      }
      const files = Array.isArray(c.files) ? (c.files as DeployFileDef[]) : [];
      if (!files.length) {
        return t('serviceList.deployFilesRequired');
      }
      for (let i = 0; i < files.length; i += 1) {
        const pathError = validateDeployFilePath(
          files[i]?.path || '',
          files,
          t,
          i
        );
        if (pathError) {
          return pathError;
        }
        if (!String(files[i]?.content ?? '').trim()) {
          return t('serviceList.deployFileContentRequired');
        }
      }
      return null;
    }
    case 'remote_script': {
      const commands = String(c.commandsText || '')
        .split('\n')
        .map((line: string) => line.trim())
        .filter(Boolean);
      return commands.length ? null : t('serviceList.stepCommandsRequired');
    }
    case 'compose_deploy':
      return requireText(c.deployDir, t('serviceList.deployDir'));
    case 'image_transfer':
      return requireText(c.imageName, t('serviceList.stepImageName'));
    case 'health_check':
      return requireText(c.url, t('serviceList.healthCheckUrl'));
    default:
      return t('serviceList.stepTypeInvalid');
  }
};

/** 步骤名称长度上限（与后端 PipelineStepDef.validate 一致） */
export const STEP_NAME_MAX_LENGTH = 64;

/**
 * 步骤名称校验：非空、不超长、同一编排内不重名
 * <p>
 * 名称只用于编排列表与部署日志展示，重名不影响执行，但会让多套环境并排的流水线难以定位
 * @returns 错误文案（null=通过）
 */
export const validateStepName = (
  step: PipelineStep,
  steps: PipelineStep[],
  t: TranslateFunction
): string | null => {
  const name = String(step.name || '').trim();
  if (!name) {
    return t('serviceList.stepNameRequired');
  }
  if (name.length > STEP_NAME_MAX_LENGTH) {
    return t('serviceList.stepNameTooLong', { max: STEP_NAME_MAX_LENGTH });
  }
  const duplicated = steps.some(
    (item) => item !== step && String(item.name || '').trim() === name
  );
  return duplicated ? t('serviceList.stepNameDuplicate', { name }) : null;
};

/** 整套编排的名称校验，返回首个问题步骤的下标与文案（null=通过）：重名只判后出现的那一个，便于定位刚改坏的步骤 */
export const validateStepNames = (
  steps: PipelineStep[],
  t: TranslateFunction
): { index: number; message: string } | null => {
  const used = new Set<string>();
  for (let i = 0; i < steps.length; i += 1) {
    const name = String(steps[i]?.name || '').trim();
    if (!name) {
      return { index: i, message: t('serviceList.stepNameRequired') };
    }
    if (name.length > STEP_NAME_MAX_LENGTH) {
      return {
        index: i,
        message: t('serviceList.stepNameTooLong', { max: STEP_NAME_MAX_LENGTH }),
      };
    }
    if (used.has(name)) {
      return { index: i, message: t('serviceList.stepNameDuplicate', { name }) };
    }
    used.add(name);
  }
  return null;
};

/**
 * 归一化步骤配置为后端格式（script 的 commandsText → commands 数组）
 */
export const normalizeSteps = (steps: PipelineStep[]): PipelineStep[] =>
  steps.map((step) => {
    const config = { ...step.config };
    if (step.type === 'script') {
      config.commands = String(config.commandsText || '')
        .split('\n')
        .map((line: string) => line.trim())
        .filter(Boolean);
      delete config.commandsText;
      // 执行位置：local-平台本机（默认） build-构建机 target-目标服务器
      if (!config.where) {
        config.where = 'local';
      }
    }
    if (step.type === 'docker_build') {
      // Dockerfile 双模式：inline 只下发内容（后端写临时文件），path 只下发相对路径，另一字段剔除
      if (config.dockerfileMode === 'inline') {
        delete config.dockerfile;
      } else {
        config.dockerfileMode = 'path';
        delete config.dockerfileContent;
      }
      // 构建参数编辑行（{key,value}[]）→ 后端 Map（{K:V}），空 KEY 行丢弃
      const rows = Array.isArray(config.buildArgs) ? config.buildArgs : [];
      const args: Record<string, string> = {};
      rows.forEach((row: { key?: string; value?: string }) => {
        const key = String(row?.key || '').trim();
        if (key) {
          args[key] = String(row?.value ?? '');
        }
      });
      if (Object.keys(args).length > 0) {
        config.buildArgs = args;
      } else {
        delete config.buildArgs;
      }
    }
    if (step.type === 'remote_script') {
      config.commands = String(config.commandsText || '')
        .split('\n')
        .map((line: string) => line.trim())
        .filter(Boolean);
      delete config.commandsText;
      // 执行目录留空时使用目标机默认目录
      if (!String(config.workDir || '').trim()) {
        delete config.workDir;
      }
    }
    if (step.type === 'deploy_files') {
      // 未覆盖时后端使用服务默认部署目录
      if (!String(config.deployDir || '').trim()) {
        delete config.deployDir;
      }
      // 部署文件随步骤下发：路径去空格、权限补默认值
      const files = Array.isArray(config.files)
        ? (config.files as DeployFileDef[])
        : [];
      config.files = files.map((file) => ({
        path: String(file?.path || '').trim(),
        content: String(file?.content ?? ''),
        mode: file?.mode || '644',
      }));
    }
    if (step.type === 'docker_run') {
      config.command = String(config.commandsText || '')
        .split('\n')
        .map((line: string) => line.trim())
        .filter(Boolean);
      delete config.commandsText;
      if (config.mode === 'host') {
        // 宿主机工具链模式：不发送镜像与环境变量，保留工具链 ID
        delete config.envsText;
        delete config.envs;
        delete config.image;
      } else {
        config.envs = String(config.envsText || '')
          .split('\n')
          .map((line: string) => line.trim())
          .filter(Boolean);
        delete config.envsText;
        delete config.toolchainIds;
      }
    }
    if (step.type === 'image_transfer') {
      config.transport = config.transport === 'stream' ? 'stream' : 'sftp';
      config.compress = config.compress !== false;
    }
    if (step.type === 'compose_deploy') {
      config.skipPull = config.skipPull === true;
      config.profileEnvFile = config.profileEnvFile === true;
    }
    if (step.type === 'git_checkout') {
      // 检出后清理未跟踪文件开关：未勾选归一为 false（后端默认亦为 false）
      config.clean = config.clean === true;
    }
    // 凭据引用：空值不下发，避免后端误判为引用
    if (!config.credential) {
      delete config.credential;
    }
    // 高级选项随步骤根字段下发（空值/关省略，保持配置精简）
    const condition = String(step.condition || '').trim();
    const timeoutSeconds = Number(step.timeoutSeconds);
    const retryCount = Number(step.retryCount);
    const retryIntervalSeconds = Number(step.retryIntervalSeconds);
    const parallelGroup = Number(step.parallelGroup);
    return {
      type: step.type,
      name: String(step.name || '').trim(),
      config,
      ...(condition ? { condition } : {}),
      ...(step.continueOnError ? { continueOnError: true } : {}),
      ...(step.manualConfirm ? { manualConfirm: true } : {}),
      ...(Number.isFinite(timeoutSeconds) && timeoutSeconds > 0
        ? { timeoutSeconds }
        : {}),
      ...(Number.isFinite(retryCount) && retryCount > 0 ? { retryCount } : {}),
      ...(Number.isFinite(retryIntervalSeconds) &&
      retryCount > 0 &&
      retryIntervalSeconds > 0
        ? { retryIntervalSeconds }
        : {}),
      ...(Number.isFinite(parallelGroup) && parallelGroup > 0
        ? { parallelGroup }
        : {}),
    };
  });

/**
 * 后端步骤配置 → 编辑态：commands/command/envs 数组还原为多行文本（修复编辑时回显为空）
 */
export const toEditSteps = (steps: PipelineStep[]): PipelineStep[] =>
  steps.map((step) => {
    const config = { ...step.config } as Record<string, any>;
    if (step.type === 'script') {
      const commands = Array.isArray(config.commands)
        ? config.commands.map(String)
        : [];
      config.commandsText = commands.join('\n');
      delete config.commands;
      // 旧数据无 where 字段，按平台本机兼容回显
      if (!config.where) {
        config.where = 'local';
      }
    }
    if (step.type === 'docker_build') {
      // Dockerfile 双模式回显：有内容即为内联，否则为路径（旧数据无 mode 字段按路径兼容）
      if (!config.dockerfileMode) {
        config.dockerfileMode = String(config.dockerfileContent || '').trim()
          ? 'inline'
          : 'path';
      }
      if (typeof config.dockerfileContent !== 'string') {
        config.dockerfileContent = '';
      }
      // 后端 buildArgs（{K:V} 对象）→ 编辑行数组
      if (
        config.buildArgs &&
        !Array.isArray(config.buildArgs) &&
        typeof config.buildArgs === 'object'
      ) {
        config.buildArgs = Object.entries(config.buildArgs).map(
          ([key, value]) => ({ key, value: String(value) })
        );
      } else if (!Array.isArray(config.buildArgs)) {
        config.buildArgs = [];
      }
    }
    if (step.type === 'remote_script') {
      const commands = Array.isArray(config.commands)
        ? config.commands.map(String)
        : [];
      config.commandsText = commands.join('\n');
      delete config.commands;
    }
    if (step.type === 'deploy_files') {
      // 旧数据的文件存在服务级 deployFiles，这里只补齐步骤内文件权限默认值
      const files = Array.isArray(config.files) ? config.files : [];
      config.files = files.map((file: DeployFileDef) => ({
        path: String(file?.path || ''),
        content: String(file?.content ?? ''),
        mode: file?.mode || '644',
      }));
    }
    if (step.type === 'docker_login') {
      // 旧数据无 scope，默认构建机登录
      if (!config.scope) {
        config.scope = 'local';
      }
    }
    if (step.type === 'image_transfer') {
      if (!config.transport) {
        config.transport = 'sftp';
      }
      config.compress = config.compress !== false;
    }
    if (step.type === 'compose_deploy') {
      config.skipPull = config.skipPull === true;
      config.profileEnvFile = config.profileEnvFile === true;
    }
    if (step.type === 'docker_run') {
      const command = Array.isArray(config.command)
        ? config.command.map(String)
        : [];
      const envs = Array.isArray(config.envs) ? config.envs.map(String) : [];
      config.commandsText = command.join('\n');
      config.envsText = envs.join('\n');
      // 旧数据无 mode 字段，按容器构建兼容回显
      if (!config.mode) {
        config.mode = 'container';
      }
      if (!Array.isArray(config.toolchainIds)) {
        config.toolchainIds = [];
      }
      delete config.command;
      delete config.envs;
    }
    return { ...step, config };
  });

/** 步骤类型合法性校验（模板导入用） */
export const isValidStepType = (type: unknown): type is StepType =>
  STEP_TYPES.includes(type as StepType);
