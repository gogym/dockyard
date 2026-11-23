import type { PipelineStep } from '@/api/service';
import { defaultConfig, type TranslateFunction } from './use-pipeline-steps';
import type { StepTemplateDef } from '../step-meta';

/**
 * 流水线模板：我的模板（localStorage）与内置模板的步骤实例化、名称去重
 */

/** 我的模板存储键（仅浏览器本地；跨人传递仍用导出/导入 JSON） */
const MY_TEMPLATE_KEY = 'dy:pipeline-templates';

export interface MyTemplate {
  id: string;
  name: string;
  savedAt: string;
  steps: PipelineStep[];
}

export const loadMyTemplates = (): MyTemplate[] => {
  try {
    const raw = localStorage.getItem(MY_TEMPLATE_KEY);
    return raw ? (JSON.parse(raw) as MyTemplate[]) : [];
  } catch {
    return [];
  }
};

export const persistMyTemplates = (templates: MyTemplate[]) => {
  localStorage.setItem(MY_TEMPLATE_KEY, JSON.stringify(templates));
};

/** 生成不重名的步骤名称 */
const uniqueName = (base: string, used: Set<string>): string => {
  let name = base;
  let seq = 2;
  while (used.has(name)) {
    name = `${base} ${seq++}`;
  }
  return name;
};

/** 生成步骤默认名称：取类型显示名，与已有步骤重名时自动追加序号 */
export const buildStepName = (
  type: PipelineStep['type'],
  existingNames: Set<string>,
  t: TranslateFunction
) => uniqueName(t(`serviceList.stepType_${type}`), existingNames);

/** 模板步骤实例化：默认配置 + 模板覆盖，名称按类型自动生成并去重 */
export const buildStepsFromTemplate = (
  tpl: StepTemplateDef,
  t: TranslateFunction,
  opts: { deployDir?: string } = {}
): PipelineStep[] => {
  const names = new Set<string>();
  return tpl.steps.map((item) => {
    const name = uniqueName(t(`serviceList.stepType_${item.type}`), names);
    names.add(name);
    return {
      type: item.type,
      name,
      config: { ...defaultConfig(item.type, opts), ...(item.config || {}) },
    };
  });
};

/** 追加模式下的名称去重（保留已有名称，重名的加序号） */
export const ensureUniqueStepNames = (
  steps: PipelineStep[],
  t: TranslateFunction
) => {
  const used = new Set<string>();
  steps.forEach((step) => {
    const base = step.name || t(`serviceList.stepType_${step.type}`);
    const name = uniqueName(base, used);
    used.add(name);
    step.name = name;
  });
};
