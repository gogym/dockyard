import type { PipelineStep } from '@/api/service';

/**
 * 服务级模板：整套编排快照（步骤 + 变量组 + 部署目录/类型），存浏览器本地
 * <p>
 * 与步骤级"我的模板"（use-pipeline-template.ts）互补：这里保存的是可一键复制整套发布流程的服务骨架，
 * 新建同类服务时套用后只需补服务器/凭据等环境差异项
 */

/** 服务模板存储键（仅浏览器本地） */
const SERVICE_TEMPLATE_KEY = 'dy:service-templates';

export interface ServiceTemplate {
  id: string;
  name: string;
  savedAt: string;
  steps: PipelineStep[];
  variables: { key: string; value: string }[];
  deployDir: string;
  deployType: string;
  serviceType: string;
}

export const loadServiceTemplates = (): ServiceTemplate[] => {
  try {
    const raw = localStorage.getItem(SERVICE_TEMPLATE_KEY);
    return raw ? (JSON.parse(raw) as ServiceTemplate[]) : [];
  } catch {
    return [];
  }
};

export const persistServiceTemplates = (templates: ServiceTemplate[]) => {
  localStorage.setItem(SERVICE_TEMPLATE_KEY, JSON.stringify(templates));
};
