import { describe, expect, it } from 'vitest';
import type { DeployFileDef, PipelineStep, StepType } from '@/api/service';
import {
  defaultConfig,
  DEPLOY_FILE_PATH_PATTERN,
  filesOfStep,
  isValidStepType,
  migrateServiceFiles,
  normalizeSteps,
  toEditSteps,
  validateDeployFilePath,
  validateStep,
  validateStepName,
  validateStepNames,
  STEP_NAME_MAX_LENGTH,
  type TranslateFunction,
} from './use-pipeline-steps';

const t: TranslateFunction = (key) => key;

const step = (type: StepType, config: Record<string, any>, extra: Partial<PipelineStep> = {}): PipelineStep =>
  ({ type, name: type, config, ...extra } as PipelineStep);

describe('defaultConfig', () => {
  it('健康检查默认超时/间隔', () => {
    expect(defaultConfig('health_check')).toEqual({
      url: '',
      timeoutSeconds: 300,
      intervalSeconds: 10,
    });
  });

  it('docker_run 默认走构建机本地工具链', () => {
    expect(defaultConfig('docker_run').mode).toBe('host');
  });

  it('remote_script/compose_deploy 复用服务部署目录', () => {
    expect(defaultConfig('remote_script', { deployDir: '/opt/app' }).workDir).toBe('/opt/app');
    expect(defaultConfig('compose_deploy', { deployDir: '/opt/app' }).deployDir).toBe('/opt/app');
  });

  it('compose_deploy 默认关闭 profile 环境文件叠加', () => {
    expect(defaultConfig('compose_deploy').profileEnvFile).toBe(false);
  });

  it('script 默认本机执行', () => {
    expect(defaultConfig('script').where).toBe('local');
  });
});

describe('validateDeployFilePath', () => {
  const files: DeployFileDef[] = [
    { path: 'app.yml', content: 'a', mode: '644' },
    { path: 'conf/app.conf', content: 'b', mode: '644' },
  ];

  it('空路径必填', () => {
    expect(validateDeployFilePath('  ', files, t)).toBe('serviceList.deployFilePathRequired');
  });

  it('禁止绝对路径、越级与非法字符', () => {
    expect(validateDeployFilePath('/etc/x', files, t)).toBe('serviceList.deployFilePathInvalid');
    expect(validateDeployFilePath('../a.yml', files, t)).toBe('serviceList.deployFilePathInvalid');
    expect(validateDeployFilePath('a b/c.yml', files, t)).toBe('serviceList.deployFilePathInvalid');
  });

  it('同列表内路径不可重复，编辑自身时忽略', () => {
    expect(validateDeployFilePath('app.yml', files, t, 0)).toBeNull();
    expect(validateDeployFilePath('app.yml', files, t, 1)).toBe('serviceList.deployFilePathDuplicate');
  });

  it('合法相对路径通过', () => {
    expect(validateDeployFilePath('logs/app.log', files, t)).toBeNull();
  });

  it('白名单正则与实现一致', () => {
    expect(DEPLOY_FILE_PATH_PATTERN.test('a-b_c.d/e.txt')).toBe(true);
    expect(DEPLOY_FILE_PATH_PATTERN.test('中文.txt')).toBe(false);
  });
});

describe('validateStep', () => {
  it('git_checkout 逐字段必填', () => {
    expect(validateStep(step('git_checkout', {}), t)).toBe('serviceList.stepFieldRequired');
    expect(
      validateStep(
        step('git_checkout', {
          repoUrl: 'r',
          branch: 'main',
          workspace: '/w',
          credential: '',
        }),
        t
      )
    ).toBe('serviceList.stepFieldRequired');
  });

  it('script 命令不能全为空行', () => {
    expect(validateStep(step('script', { commandsText: '  \n \n' }), t)).toBe(
      'serviceList.stepCommandsRequired'
    );
    expect(validateStep(step('script', { commandsText: 'echo ok' }), t)).toBeNull();
  });

  it('docker_run host 模式要求工具链，容器模式要求镜像', () => {
    expect(
      validateStep(step('docker_run', { mode: 'host', workspace: '/w', commandsText: 'x' }), t)
    ).toBe('serviceList.stepToolchainRequired');
    expect(
      validateStep(
        step('docker_run', { mode: 'container', workspace: '/w', commandsText: 'x', image: '' }),
        t
      )
    ).toBe('serviceList.stepFieldRequired');
  });

  it('deploy_files：目录必须绝对路径、文件必填、内容必填', () => {
    expect(
      validateStep(step('deploy_files', { deployDir: 'opt/app', files: [{ path: 'a', content: 'x' }] }), t)
    ).toBe('serviceList.stepDeployDirInvalid');
    expect(
      validateStep(step('deploy_files', { deployDir: '/opt/app', files: [] }), t)
    ).toBe('serviceList.deployFilesRequired');
    expect(
      validateStep(step('deploy_files', { deployDir: '/opt/app', files: [{ path: 'a', content: ' ' }] }), t)
    ).toBe('serviceList.deployFileContentRequired');
  });

  it('health_check 必填 URL', () => {
    expect(validateStep(step('health_check', { url: '' }), t)).toBe('serviceList.stepFieldRequired');
  });
});

describe('validateStepName', () => {
  const named = (name: string): PipelineStep =>
    step('docker_build', { contextDir: '.', imageName: 'img' }, { name });

  it('空名称必填', () => {
    expect(validateStepName(named('  '), [], t)).toBe(
      'serviceList.stepNameRequired'
    );
  });

  it('超过 64 字拦截', () => {
    expect(
      validateStepName(named('a'.repeat(STEP_NAME_MAX_LENGTH + 1)), [], t)
    ).toBe('serviceList.stepNameTooLong');
  });

  it('同一编排内不可重名，比对自身时忽略', () => {
    const a = named('构建镜像');
    const b = named('构建镜像');
    expect(validateStepName(a, [a, b], t)).toBe('serviceList.stepNameDuplicate');
    expect(validateStepName(a, [a], t)).toBeNull();
    expect(validateStepName(a, [a, named('构建镜像-preview')], t)).toBeNull();
  });

  it('validateStepNames 返回首个问题步骤的下标与文案', () => {
    const ok = named('拉取源码');
    const bad = named('拉取源码');
    expect(validateStepNames([ok], t)).toBeNull();
    expect(validateStepNames([ok, bad], t)).toEqual({
      index: 1,
      message: 'serviceList.stepNameDuplicate',
    });
  });
});

describe('normalizeSteps', () => {
  it('名称去首尾空格', () => {
    const [out] = normalizeSteps([
      step('script', { commandsText: 'x' }, { name: ' 构建镜像 ' }),
    ]);
    expect(out.name).toBe('构建镜像');
  });

  it('script：commandsText → commands 数组，默认 where=local', () => {
    const [out] = normalizeSteps([
      step('script', { commandsText: ' echo a \n\necho b\n' }),
    ]);
    expect(out.config.commands).toEqual(['echo a', 'echo b']);
    expect(out.config.commandsText).toBeUndefined();
    expect(out.config.where).toBe('local');
  });

  it('docker_build：编辑行数组 → Map，空 KEY 行丢弃，全空删除字段', () => {
    const [withArgs] = normalizeSteps([
      step('docker_build', { contextDir: '.', imageName: 'app', buildArgs: [{ key: 'V', value: '1' }, { key: ' ', value: 'x' }] }),
    ]);
    expect(withArgs.config.buildArgs).toEqual({ V: '1' });

    const [noArgs] = normalizeSteps([
      step('docker_build', { contextDir: '.', imageName: 'app', buildArgs: [{ key: '', value: '1' }] }),
    ]);
    expect('buildArgs' in noArgs.config).toBe(false);
  });

  it('docker_build：inline 模式删除路径字段，path 模式删除内容并补默认 mode', () => {
    const [inline] = normalizeSteps([
      step('docker_build', { contextDir: '.', imageName: 'app', dockerfileMode: 'inline', dockerfile: 'Dockerfile', dockerfileContent: 'FROM x' }),
    ]);
    expect('dockerfile' in inline.config).toBe(false);
    expect(inline.config.dockerfileContent).toBe('FROM x');

    const [path] = normalizeSteps([
      step('docker_build', { contextDir: '.', imageName: 'app', dockerfile: 'Dockerfile', dockerfileContent: 'stale' }),
    ]);
    expect(path.config.dockerfileMode).toBe('path');
    expect('dockerfileContent' in path.config).toBe(false);
    expect(path.config.dockerfile).toBe('Dockerfile');
  });

  it('docker_run：host 模式删除镜像/环境变量并保留工具链；container 模式相反', () => {
    const [host] = normalizeSteps([
      step('docker_run', { mode: 'host', workspace: '/w', commandsText: 'x', image: 'img', envsText: 'A=1', toolchainIds: [3] }),
    ]);
    expect(host.config.command).toEqual(['x']);
    expect('image' in host.config).toBe(false);
    expect('envs' in host.config).toBe(false);
    expect(host.config.toolchainIds).toEqual([3]);

    const [container] = normalizeSteps([
      step('docker_run', { mode: 'container', image: 'img', workspace: '/w', commandsText: 'x', envsText: 'A=1', toolchainIds: [3] }),
    ]);
    expect(container.config.envs).toEqual(['A=1']);
    expect('toolchainIds' in container.config).toBe(false);
  });

  it('deploy_files：路径去空格、权限补默认、空 deployDir 删除', () => {
    const [out] = normalizeSteps([
      step('deploy_files', { deployDir: '', files: [{ path: ' app.yml ', content: 'x' } as DeployFileDef] }),
    ]);
    expect('deployDir' in out.config).toBe(false);
    expect(out.config.files).toEqual([{ path: 'app.yml', content: 'x', mode: '644' }]);
  });

  it('高级选项：空值不下发，retryInterval 依赖 retryCount', () => {
    const [out] = normalizeSteps([
      step('script', { commandsText: 'x' }, {
        condition: 'failure()',
        continueOnError: true,
        manualConfirm: true,
        timeoutSeconds: 60,
        retryCount: 2,
        retryIntervalSeconds: 5,
        parallelGroup: 1,
      }),
    ]);
    expect(out.condition).toBe('failure()');
    expect(out.continueOnError).toBe(true);
    expect(out.manualConfirm).toBe(true);
    expect(out.timeoutSeconds).toBe(60);
    expect(out.retryCount).toBe(2);
    expect(out.retryIntervalSeconds).toBe(5);
    expect(out.parallelGroup).toBe(1);

    const [plain] = normalizeSteps([
      step('script', { commandsText: 'x' }, { retryCount: 0, retryIntervalSeconds: 5 }),
    ]);
    expect('condition' in plain).toBe(false);
    expect('retryCount' in plain).toBe(false);
    expect('retryIntervalSeconds' in plain).toBe(false);
  });

  it('空 credential 不下发', () => {
    const [out] = normalizeSteps([step('docker_push', { imageName: 'img', credential: '' })]);
    expect('credential' in out.config).toBe(false);
  });

  it('image_transfer/compose_deploy 布尔归一化', () => {
    const [tr] = normalizeSteps([step('image_transfer', { imageName: 'img' })]);
    expect(tr.config.transport).toBe('sftp');
    expect(tr.config.compress).toBe(true);

    const [cd] = normalizeSteps([step('compose_deploy', { deployDir: '/d' })]);
    expect(cd.config.skipPull).toBe(false);
    expect(cd.config.profileEnvFile).toBe(false);

    // 显式开启时保持 true，非布尔（旧数据/脏值）归一化为 false
    const [on] = normalizeSteps([
      step('compose_deploy', { deployDir: '/d', profileEnvFile: true }),
    ]);
    expect(on.config.profileEnvFile).toBe(true);
    const [dirty] = normalizeSteps([
      step('compose_deploy', { deployDir: '/d', profileEnvFile: 'yes' }),
    ]);
    expect(dirty.config.profileEnvFile).toBe(false);
  });
});

describe('toEditSteps（后端态 → 编辑态）', () => {
  it('script：commands 数组还原为多行文本', () => {
    const [out] = toEditSteps([step('script', { commands: ['a', 'b'], where: undefined })]);
    expect(out.config.commandsText).toBe('a\nb');
    expect('commands' in out.config).toBe(false);
    expect(out.config.where).toBe('local');
  });

  it('docker_build：Map 还原为编辑行数组', () => {
    const [out] = toEditSteps([step('docker_build', { buildArgs: { V: '1', X: 2 } })]);
    expect(out.config.buildArgs).toEqual([
      { key: 'V', value: '1' },
      { key: 'X', value: '2' },
    ]);
  });

  it('docker_build：有内容回显 inline，无内容回显 path', () => {
    const [inline] = toEditSteps([step('docker_build', { dockerfileContent: 'FROM x' })]);
    expect(inline.config.dockerfileMode).toBe('inline');

    const [path] = toEditSteps([step('docker_build', { dockerfile: 'Dockerfile' })]);
    expect(path.config.dockerfileMode).toBe('path');
    expect(path.config.dockerfileContent).toBe('');
  });

  it('docker_run：command/envs 还原为文本，旧数据补默认 mode', () => {
    const [out] = toEditSteps([step('docker_run', { command: ['x'], envs: ['A=1'], workspace: '/w' })]);
    expect(out.config.commandsText).toBe('x');
    expect(out.config.envsText).toBe('A=1');
    expect(out.config.mode).toBe('container');
    expect(out.config.toolchainIds).toEqual([]);
  });

  it('docker_login/image_transfer 旧数据补默认值', () => {
    const [login] = toEditSteps([step('docker_login', { registry: 'r' })]);
    expect(login.config.scope).toBe('local');

    const [tr] = toEditSteps([step('image_transfer', { imageName: 'img' })]);
    expect(tr.config.transport).toBe('sftp');
    expect(tr.config.compress).toBe(true);
  });

  it('compose_deploy：profileEnvFile 布尔归一化回显', () => {
    const [on] = toEditSteps([step('compose_deploy', { profileEnvFile: true })]);
    expect(on.config.profileEnvFile).toBe(true);

    const [legacy] = toEditSteps([step('compose_deploy', { deployDir: '/d' })]);
    expect(legacy.config.profileEnvFile).toBe(false);
  });
});

describe('辅助函数', () => {
  it('filesOfStep：仅 deploy_files 步骤返回文件列表', () => {
    expect(filesOfStep(step('deploy_files', { files: [{ path: 'a', content: 'x' }] }))).toHaveLength(1);
    expect(filesOfStep(step('script', { files: [{ path: 'a', content: 'x' }] }))).toEqual([]);
    expect(filesOfStep(null)).toEqual([]);
  });

  it('isValidStepType', () => {
    expect(isValidStepType('script')).toBe(true);
    expect(isValidStepType('unknown_type')).toBe(false);
  });

  it('migrateServiceFiles：带入首个未配置文件的 deploy_files 步骤', () => {
    const serviceFiles = [{ path: 'a.yml', content: 'x', mode: '644' } as DeployFileDef];
    const emptyStep = step('deploy_files', { deployDir: '/d', files: [] });
    const filledStep = step('deploy_files', { deployDir: '/d', files: [{ path: 'b', content: 'y' }] });
    const result = migrateServiceFiles([emptyStep, filledStep], serviceFiles);
    expect(result[0].config.files).toEqual(serviceFiles);
    expect(result[1].config.files).toEqual([{ path: 'b', content: 'y' }]);

    // 无服务级文件时原样返回
    const untouched = [emptyStep];
    expect(migrateServiceFiles(untouched, [])).toBe(untouched);
  });
});
