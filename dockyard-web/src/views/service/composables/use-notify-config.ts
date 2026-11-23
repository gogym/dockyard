/**
 * 通知渠道配置：表单片段类型与渠道参数组装/回填（主表单与配置弹窗共用）
 */

export interface NotifyConfigState {
  webhook: string;
  secret: string;
  host: string;
  port: string;
  username: string;
  password: string;
  from: string;
  to: string;
  subject: string;
  ssl: boolean;
}

/** 服务表单中与通知配置相关的片段 */
interface NotifyFormFragment {
  notifyChannel: string;
  notifyWebhook: string;
  notifyConfig: NotifyConfigState;
  notifyTemplate: string;
}

/** webhook 类渠道（参数为 URL + 可选签名密钥） */
export const WEBHOOK_CHANNELS = [
  'dingtalk',
  'wecom',
  'feishu',
  'slack',
  'webhook',
];

/** 是否支持签名密钥（钉钉/飞书） */
export const supportSecretOf = (channel: string): boolean =>
  channel === 'dingtalk' || channel === 'feishu';

/** 组装渠道参数（仅保留当前渠道相关且非空的键；ssl 转字符串） */
export const buildNotifyConfig = (
  form: NotifyFormFragment
): Record<string, string> | undefined => {
  const cfg = form.notifyConfig;
  const result: Record<string, string> = {};
  if (form.notifyChannel === 'email') {
    if (cfg.host) {
      result.host = cfg.host;
    }
    if (cfg.port) {
      result.port = cfg.port;
    }
    if (cfg.username) {
      result.username = cfg.username;
    }
    if (cfg.password) {
      result.password = cfg.password;
    }
    if (cfg.from) {
      result.from = cfg.from;
    }
    if (cfg.to) {
      result.to = cfg.to;
    }
    if (cfg.subject) {
      result.subject = cfg.subject;
    }
    result.ssl = cfg.ssl ? 'true' : 'false';
  } else if (WEBHOOK_CHANNELS.includes(form.notifyChannel)) {
    if (cfg.webhook) {
      result.webhook = cfg.webhook;
    }
    if (supportSecretOf(form.notifyChannel) && cfg.secret) {
      result.secret = cfg.secret;
    }
  }
  return Object.keys(result).length ? result : undefined;
};

/** 回填渠道参数到表单 */
export const applyNotifyConfig = (
  form: NotifyFormFragment,
  config: Record<string, string> | null | undefined
) => {
  Object.assign(form.notifyConfig, {
    webhook: config?.webhook || '',
    secret: config?.secret || '',
    host: config?.host || '',
    port: config?.port || '',
    username: config?.username || '',
    password: config?.password || '',
    from: config?.from || '',
    to: config?.to || '',
    subject: config?.subject || '',
    ssl: config?.ssl === 'true',
  });
};
