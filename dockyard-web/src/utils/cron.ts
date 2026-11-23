/**
 * Spring CronExpression（6 字段：秒 分 时 日 月 周）的轻量校验与下次执行时间计算。
 *
 * 语义对齐后端 TriggerMonitorService 使用的 org.springframework.scheduling.support.CronExpression：
 * - 周（day-of-week）：0/7 = 周日，1 = 周一 …… 6 = 周六（注意与 Quartz 的 1=SUN 不同）
 * - 支持数值、英文缩写（JAN/DEC、SUN/SAT）、* ?、列表、区间、步进
 * - L / W / # 等特殊语法可校验通过，但不支持计算下次执行时间
 */

const MONTH_NAMES: Record<string, number> = {
  JAN: 1, FEB: 2, MAR: 3, APR: 4, MAY: 5, JUN: 6,
  JUL: 7, AUG: 8, SEP: 9, OCT: 10, NOV: 11, DEC: 12,
};

const WEEK_NAMES: Record<string, number> = {
  SUN: 0, MON: 1, TUE: 2, WED: 3, THU: 4, FRI: 5, SAT: 6,
};

const RANGES: Array<{ min: number; max: number }> = [
  { min: 0, max: 59 }, // 秒
  { min: 0, max: 59 }, // 分
  { min: 0, max: 23 }, // 时
  { min: 1, max: 31 }, // 日
  { min: 1, max: 12 }, // 月
  { min: 0, max: 7 }, // 周
];

/** 周 7 归一化为 0（周日），与 Spring 语义一致 */
const normWeek = (value: number, idx: number): number =>
  idx === 5 && value === 7 ? 0 : value;

function toValue(token: string, idx: number): number | null {
  if (/^\d+$/.test(token)) {
    const n = parseInt(token, 10);
    const { min, max } = RANGES[idx];
    if (n < min || n > max) {return null;}
    return normWeek(n, idx);
  }
  const upper = token.toUpperCase();
  if (idx === 4 && MONTH_NAMES[upper] !== undefined) {return MONTH_NAMES[upper];}
  if (idx === 5 && WEEK_NAMES[upper] !== undefined) {return WEEK_NAMES[upper];}
  return null;
}

/** 单字段展开为允许值集合；返回 null 表示语法非法 */
function expandField(
  field: string,
  idx: number
): { values: Set<number>; full: boolean } | null {
  if (!/^[0-9A-Za-z*,/?-]+$/.test(field)) {return null;}
  if (/[LW#]/.test(field)) {return null;} // 特殊语法不做数值展开（调用方单独提示）
  const { min, max } = RANGES[idx];
  const values = new Set<number>();
  let full = false;

  for (const part of field.split(',')) {
    if (part === '*' || part === '?') {
      for (let v = min; v <= max; v += 1) {values.add(normWeek(v, idx));}
      full = true;
      continue;
    }
    const m = part.match(/^(\*|[0-9A-Za-z]+)(?:-([0-9A-Za-z]+))?(?:\/([0-9]+))?$/);
    if (!m) {return null;}
    const step = m[3] ? parseInt(m[3], 10) : 1;
    if (step <= 0) {return null;}
    let start: number;
    let end: number;
    if (m[1] === '*') {
      start = min;
      end = max;
    } else {
      const sv = toValue(m[1], idx);
      if (sv === null) {return null;}
      start = sv;
      if (m[2]) {
        const ev = toValue(m[2], idx);
        if (ev === null) {return null;}
        end = ev;
        if (end < start) {return null;}
      } else {
        // a/b → 从 a 步进到上限；a → 单值
        end = m[3] ? max : start;
      }
    }
    for (let v = start; v <= end; v += step) {values.add(normWeek(v, idx));}
  }

  if (!values.size) {return null;}
  return { values, full };
}

/** 表达式是否语法有效 */
export function isValidCron(expr: string): boolean {
  const fields = expr.trim().split(/\s+/);
  if (fields.length !== 6) {return false;}
  return fields.every((f, i) => expandField(f, i) !== null);
}

/** 表达式是否包含无法计算的 L/W/# 特殊语法 */
export function hasCronSpecialSyntax(expr: string): boolean {
  return expr.split(/\s+/).some((f) => /[LW#]/.test(f));
}

/**
 * 计算下次执行时间（最多 count 个）。
 * 日/周同时受限时按“或”匹配（与 Spring/Quartz 语义一致）；一个为 * 或 ? 时按另一个。
 */
export function cronNext(
  expr: string,
  count = 5,
  from: Date = new Date()
): Date[] {
  const fields = expr.trim().split(/\s+/);
  if (fields.length !== 6) {return [];}
  const expanded = fields.map((f, i) => expandField(f, i));
  if (expanded.some((f) => f === null)) {return [];}
  const [sec, min, hr, dom, mon, dow] = expanded as Array<{
    values: Set<number>;
    full: boolean;
  }>;

  const domRestricted = !dom.full;
  const dowRestricted = !dow.full;
  const dayMatches = (d: Date): boolean => {
    const domOk = dom.values.has(d.getDate());
    const dowOk = dow.values.has(d.getDay());
    if (domRestricted && dowRestricted) {return domOk || dowOk;}
    if (domRestricted) {return domOk;}
    if (dowRestricted) {return dowOk;}
    return true;
  };

  const result: Date[] = [];
  const base = new Date(from.getFullYear(), from.getMonth(), from.getDate());
  const secs = [...sec.values].sort((a, b) => a - b);
  const mins = [...min.values].sort((a, b) => a - b);
  const hours = [...hr.values].sort((a, b) => a - b);

  // 最多向后看 5 年；月/日过滤先行，避免逐秒扫描无效日期
  for (let offset = 0; offset < 366 * 5 && result.length < count; offset += 1) {
    const day = new Date(base.getFullYear(), base.getMonth(), base.getDate() + offset);
    if (!mon.values.has(day.getMonth() + 1)) {continue;}
    if (!dayMatches(day)) {continue;}
    for (const h of hours) {
      for (const mi of mins) {
        for (const s of secs) {
          const t = new Date(
            day.getFullYear(),
            day.getMonth(),
            day.getDate(),
            h,
            mi,
            s
          );
          if (t.getTime() <= from.getTime()) {continue;}
          result.push(t);
          if (result.length >= count) {return result;}
        }
      }
    }
  }
  return result;
}
