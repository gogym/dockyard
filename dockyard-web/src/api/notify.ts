import { http } from '@/utils/http';
import type { Id } from './id';

/**
 * 全局通知渠道信息（与后端 NotifyChannelResp 对齐）
 */
export interface NotifyChannelItem {
  id: Id;
  name: string; // 渠道名称（如 ops-group / alert-group）
  type: string; // 渠道类型：dingtalk/wecom/feishu/slack/email/webhook
  config: Record<string, string> | null; // 渠道参数（webhook 类：webhook/secret；email 类：SMTP 配置）
  template: string | null; // 部署通知消息模板（空=默认模板）
  receiveAlert: number; // 接收告警推送（巡检失败/阈值告警）：1 开启 0 关闭
  status: number; // 1 启用 0 停用
  remark: string | null;
  createdAt: string;
  updatedAt: string;
}

/**
 * 通知渠道保存请求（新增/编辑）
 */
interface NotifyChannelSaveData {
  id?: Id;
  name: string;
  type: string;
  config?: Record<string, string>;
  template?: string;
  receiveAlert?: number;
  status?: number;
  remark?: string;
}

/**
 * 通知渠道测试请求（已保存渠道按 ID，编辑中未保存的按类型+参数）
 */
interface NotifyChannelTestData {
  id?: Id;
  type?: string;
  config?: Record<string, string>;
  template?: string;
}

/**
 * 通知渠道列表（含停用）
 */
export function listNotifyChannels() {
  return http.post<NotifyChannelItem[]>('/notify/channel/list');
}

/**
 * 保存（新增/编辑）通知渠道
 */
export function saveNotifyChannel(data: NotifyChannelSaveData) {
  return http.post<NotifyChannelItem>('/notify/channel/save', data);
}

/**
 * 删除通知渠道（被服务选用时后端拒绝）
 */
export function deleteNotifyChannel(id: Id) {
  return http.post<void>('/notify/channel/delete', { id });
}

/**
 * 发送测试消息
 */
export function testGlobalNotifyChannel(data: NotifyChannelTestData) {
  return http.post<void>('/notify/channel/test', data);
}
