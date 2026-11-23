/**
 * 全局共享的前端运行时常量
 * （与业务语义绑定的数值统一收敛于此，避免散落在各组件中的魔法值）
 */

/** 部署列表存在进行中任务时的自动刷新间隔（毫秒） */
export const ACTIVE_TASK_REFRESH_INTERVAL_MS = 5 * 1000;

/** 组发布运行状态轮询间隔（毫秒） */
export const GROUP_RUNS_POLL_INTERVAL_MS = 5 * 1000;

/** 通知中心/审批角标等未读数轮询间隔（毫秒） */
export const BADGE_POLL_INTERVAL_MS = 30 * 1000;
