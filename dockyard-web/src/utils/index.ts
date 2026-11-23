import dayjs from 'dayjs';

type TargetContext = '_self' | '_parent' | '_blank' | '_top';

export const openWindow = (
  url: string,
  opts?: { target?: TargetContext; [key: string]: any }
) => {
  const { target = '_blank', ...others } = opts || {};
  window.open(
    url,
    target,
    Object.entries(others)
      .reduce((preValue: string[], curValue) => {
        const [key, value] = curValue;
        return [...preValue, `${key}=${value}`];
      }, [])
      .join(',')
  );
};

export const regexUrl = new RegExp(
  '^(?!mailto:)(?:(?:http|https|ftp)://)(?:\\S+(?::\\S*)?@)?(?:(?:(?:[1-9]\\d?|1\\d\\d|2[01]\\d|22[0-3])(?:\\.(?:1?\\d{1,2}|2[0-4]\\d|25[0-5])){2}(?:\\.(?:[0-9]\\d?|1\\d\\d|2[0-4]\\d|25[0-4]))|(?:(?:[a-z\\u00a1-\\uffff0-9]+-?)*[a-z\\u00a1-\\uffff0-9]+)(?:\\.(?:[a-z\\u00a1-\\uffff0-9]+-?)*[a-z\\u00a1-\\uffff0-9]+)*(?:\\.(?:[a-z\\u00a1-\\uffff]{2,})))|localhost)(?::\\d{2,5})?(?:(/|\\?|#)[^\\s]*)?$',
  'i'
);

/** 日期时间统一展示格式 */
const DATE_TIME_FORMAT = 'YYYY-MM-DD HH:mm:ss';

/**
 * 格式化后端时间字符串用于表格展示；空值时展示 fallback（默认 '-'）
 */
export const formatDateTime = (value?: string | null, fallback = '-') =>
  value ? dayjs(value).format(DATE_TIME_FORMAT) : fallback;

/** 头像/标识底色候选，与设计系统主色板一致 */
const AVATAR_COLORS = [
  '#165DFF',
  '#00B2A2',
  '#F77234',
  '#722ED1',
  '#0FC6C2',
  '#F53F3F',
];

/** 根据文本稳定映射到候选色，同一账号始终得到同一颜色 */
export const hashColor = (text: string, colors: string[] = AVATAR_COLORS) => {
  let hash = 0;
  for (let i = 0; i < text.length; i += 1) {
    hash = text.charCodeAt(i) + ((hash << 5) - hash);
  }
  return colors[Math.abs(hash) % colors.length];
};

/** 时长换算阈值（毫秒） */
const MS_PER_SECOND = 1000;
const MS_PER_MINUTE = 60 * MS_PER_SECOND;

/** 成功率分级阈值（百分比）：≥90 优、≥60 中、其余差 */
const RATE_GOOD = 90;
const RATE_WARN = 60;

/** 成功率配色分级（部署报表/服务列表/统计共用的统一口径） */
export const rateClass = (rate: number): string => {
  if (rate >= RATE_GOOD) {
    return 'rate-good';
  }
  if (rate >= RATE_WARN) {
    return 'rate-warn';
  }
  return 'rate-bad';
};

/**
 * 耗时格式化：1 秒内显示 ms；1 分钟内秒保留 1 位小数；超过 1 分钟显示分秒。
 * 部署任务耗时、步骤耗时等展示统一使用此函数。
 */
export const formatCost = (costMs?: number | null): string => {
  if (!costMs || costMs <= 0) {
    return '-';
  }
  if (costMs < MS_PER_SECOND) {
    return `${costMs}ms`;
  }
  if (costMs < MS_PER_MINUTE) {
    return `${(costMs / MS_PER_SECOND).toFixed(1)}s`;
  }
  return `${Math.floor(costMs / MS_PER_MINUTE)}m${Math.round(
    (costMs % MS_PER_MINUTE) / MS_PER_SECOND
  )}s`;
};
