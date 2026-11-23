import { describe, expect, it } from 'vitest';
import { parseAnsi, segmentStyle, stripAnsi } from './ansi';

const ESC = '\u001b';

describe('parseAnsi', () => {
  it('空输入返回空数组', () => {
    expect(parseAnsi('')).toEqual([]);
  });

  it('无转义码时返回单一片段', () => {
    expect(parseAnsi('plain text')).toEqual([{ text: 'plain text' }]);
  });

  it('标准前景色', () => {
    const segs = parseAnsi(`${ESC}[31mred${ESC}[0m tail`);
    expect(segs).toEqual([
      { text: 'red', fg: '#cd3131' },
      { text: ' tail' },
    ]);
  });

  it('组合参数：加粗 + 绿色', () => {
    const [seg] = parseAnsi(`${ESC}[1;32mok`);
    expect(seg.fg).toBe('#0dbc79');
    expect(seg.bold).toBe(true);
  });

  it('非 SGR 的 CSI 序列整体丢弃', () => {
    expect(parseAnsi(`${ESC}[2K${ESC}[1Gcleared`)).toEqual([{ text: 'cleared' }]);
  });

  it('256 色索引（196 → 红色立方角）', () => {
    const [seg] = parseAnsi(`${ESC}[38;5;196mX`);
    expect(seg.fg).toBe('#ff0000');
  });

  it('真彩色 38;2;r;g;b', () => {
    const [seg] = parseAnsi(`${ESC}[38;2;1;2;3mX`);
    expect(seg.fg).toBe('#010203');
  });

  it('背景色与高亮色', () => {
    const [seg] = parseAnsi(`${ESC}[42m${ESC}[91mX`);
    expect(seg.bg).toBe('#0dbc79');
    expect(seg.fg).toBe('#f14c4c');
  });

  it('39/49 重置颜色，22 取消加粗', () => {
    const segs = parseAnsi(`${ESC}[1;31mAB${ESC}[39mC${ESC}[22mD`);
    expect(segs[0].fg).toBe('#cd3131');
    expect(segs[0].bold).toBe(true);
    expect(segs[1].text).toBe('C');
    expect(segs[1].fg).toBeUndefined();
    expect(segs[2].text).toBe('D');
    expect(segs[2].bold).toBeUndefined();
  });

  it('下划线与斜体', () => {
    const [seg] = parseAnsi(`${ESC}[3;4mX`);
    expect(seg.italic).toBe(true);
    expect(seg.underline).toBe(true);
  });
});

describe('stripAnsi', () => {
  it('去除全部转义序列', () => {
    expect(stripAnsi(`${ESC}[31merr${ESC}[0m: ${ESC}[2Kdone`)).toBe('err: done');
  });

  it('无转义码原样返回', () => {
    expect(stripAnsi('plain')).toBe('plain');
    expect(stripAnsi('')).toBe('');
  });
});

describe('segmentStyle', () => {
  it('完整样式映射', () => {
    const style = segmentStyle({
      text: 'x',
      fg: '#ff0000',
      bg: '#00ff00',
      bold: true,
      italic: true,
      underline: true,
      dim: true,
    });
    expect(style.color).toBe('#ff0000');
    expect(style['background-color']).toBe('#00ff00');
    expect(style['font-weight']).toBe('bold');
    expect(style['font-style']).toBe('italic');
    expect(style['text-decoration']).toBe('underline');
    expect(style.opacity).toBe('0.6');
  });

  it('无样式时返回空对象', () => {
    expect(segmentStyle({ text: 'x' })).toEqual({});
  });
});
