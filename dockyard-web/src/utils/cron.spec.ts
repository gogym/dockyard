import { describe, expect, it } from 'vitest';
import { cronNext, hasCronSpecialSyntax, isValidCron } from './cron';

describe('isValidCron（Spring 6 字段语义）', () => {
  it('合法表达式', () => {
    expect(isValidCron('* * * * * ?')).toBe(true);
    expect(isValidCron('0 0 0 * * ?')).toBe(true);
    expect(isValidCron('0 0/15 * * * ?')).toBe(true);
    expect(isValidCron('0 30 9 ? * MON')).toBe(true);
    expect(isValidCron('0 0 12 ? * 7')).toBe(true); // 周 7 = 周日
    expect(isValidCron('0 0 12 1 JAN ?')).toBe(true);
    expect(isValidCron('0 0 0-6 * * ?')).toBe(true);
    expect(isValidCron('0 0 12 1,15 * ?')).toBe(true);
    expect(isValidCron('0 0 12 ? * MON-FRI')).toBe(true);
  });

  it('非法表达式', () => {
    expect(isValidCron('0 0 12 * *')).toBe(false); // 只有 5 个字段
    expect(isValidCron('0 0 25 * * ?')).toBe(false); // 时超界
    expect(isValidCron('0 60 * * * ?')).toBe(false); // 分超界
    expect(isValidCron('0 0 12 * * 8')).toBe(false); // 周超界（0-7）
    expect(isValidCron('0 0 12 * 13 ?')).toBe(false); // 月超界
    expect(isValidCron('a b c d e f')).toBe(false); // 未知字符
    expect(isValidCron('0 0 12 ? * MON-FRI/2')).toBe(true); // 区间+步进合法
  });

  it('L/W/# 特殊语法：可被 hasCronSpecialSyntax 识别，但数值展开不支持', () => {
    expect(hasCronSpecialSyntax('0 0 12 L * ?')).toBe(true);
    expect(hasCronSpecialSyntax('0 0 12 ? * 2#1')).toBe(true);
    expect(hasCronSpecialSyntax('0 0 12 * * ?')).toBe(false);
    // 当前实现：expandField 直接拒绝 L/W/#，isValidCron 返回 false（调用方需先判特殊语法）
    expect(isValidCron('0 0 12 L * ?')).toBe(false);
  });
});

describe('cronNext', () => {
  // 2026-10-30 为周五
  const from = new Date(2026, 9, 30, 10, 0, 0);

  it('每日固定时刻：当天已过则取明天', () => {
    const next = cronNext('0 0 9 * * ?', 2, from);
    expect(next).toHaveLength(2);
    expect(next[0]).toEqual(new Date(2026, 9, 31, 9, 0, 0));
    expect(next[1]).toEqual(new Date(2026, 10, 1, 9, 0, 0));
  });

  it('当天未到的时刻优先返回', () => {
    const next = cronNext('0 0 12 * * ?', 1, from);
    expect(next[0]).toEqual(new Date(2026, 9, 30, 12, 0, 0));
  });

  it('步进表达式', () => {
    const next = cronNext('0 0/15 * * * ?', 2, from);
    expect(next[0]).toEqual(new Date(2026, 9, 30, 10, 15, 0));
    expect(next[1]).toEqual(new Date(2026, 9, 30, 10, 30, 0));
  });

  it('按周过滤：周五 10 点之后取下周一', () => {
    const next = cronNext('0 30 9 ? * MON', 1, from);
    expect(next[0]).toEqual(new Date(2026, 10, 2, 9, 30, 0));
  });

  it('周 7 归一化为周日', () => {
    const next = cronNext('0 0 0 ? * 7', 1, from);
    expect(next[0]).toEqual(new Date(2026, 10, 1, 0, 0, 0));
  });

  it('年边界跨年', () => {
    const next = cronNext('0 0 0 1 1 *', 1, from);
    expect(next[0]).toEqual(new Date(2027, 0, 1, 0, 0, 0));
  });

  it('日/周同时受限时按"或"匹配（Spring 语义）', () => {
    // 每月 1 号或每周一，当天 10 点后：10-31 是周六且非 1 号 → 取 11-01（周日，也是 1 号）
    const next = cronNext('0 0 10 1 * MON', 1, from);
    expect(next[0]).toEqual(new Date(2026, 10, 1, 10, 0, 0));
  });

  it('非法表达式返回空数组', () => {
    expect(cronNext('0 0 12 * *', 1, from)).toEqual([]);
    expect(cronNext('0 0 25 * * ?', 1, from)).toEqual([]);
    expect(cronNext('0 0 12 L * ?', 1, from)).toEqual([]);
  });
});
