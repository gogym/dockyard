/**
 * ANSI 转义序列解析工具
 *
 * 构建输出（Maven / npm / docker 等）常带 SGR 颜色码，浏览器不会自动渲染，
 * 这里将一行文本解析为若干带样式的片段，供日志查看器着色展示。
 * 仅实现日志场景需要的 SGR（颜色/加粗/下划线等），其余 CSI 序列按无操作丢弃。
 */

/** 单个带样式的文本片段 */
export interface AnsiSegment {
  text: string;
  fg?: string; // 前景色（CSS 颜色）
  bg?: string; // 背景色（CSS 颜色）
  bold?: boolean;
  dim?: boolean;
  italic?: boolean;
  underline?: boolean;
}

/** 标准 8 色（偏暗背景下的可读配色，接近 VSCode 终端默认） */
const NORMAL_COLORS = [
  '#000000',
  '#cd3131',
  '#0dbc79',
  '#e5e510',
  '#2472c8',
  '#bc3fbc',
  '#11a8cd',
  '#e5e5e5',
];

/** 高亮 8 色 */
const BRIGHT_COLORS = [
  '#666666',
  '#f14c4c',
  '#23d18b',
  '#f5f543',
  '#3b8eea',
  '#d670d6',
  '#29b8db',
  '#e5e5e5',
];

/** 6x6x6 色阶值 */
const CUBE_STEPS = [0, 95, 135, 175, 215, 255];

const toHex = (n: number): string => n.toString(16).padStart(2, '0');

/**
 * 256 色索引 → CSS 颜色
 * 0-7 标准色 / 8-15 高亮色 / 16-231 6x6x6 立方 / 232-255 灰阶
 */
function color256(index: number): string | undefined {
  if (index < 0 || index > 255) {return undefined;}
  if (index < 8) {return NORMAL_COLORS[index];}
  if (index < 16) {return BRIGHT_COLORS[index - 8];}
  if (index < 232) {
    const n = index - 16;
    const r = CUBE_STEPS[Math.floor(n / 36) % 6];
    const g = CUBE_STEPS[Math.floor(n / 6) % 6];
    const b = CUBE_STEPS[n % 6];
    return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
  }
  const gray = 8 + (index - 232) * 10;
  return `#${toHex(gray)}${toHex(gray)}${toHex(gray)}`;
}

interface SgrState {
  fg?: string;
  bg?: string;
  bold: boolean;
  dim: boolean;
  italic: boolean;
  underline: boolean;
}

const createState = (): SgrState => ({
  fg: undefined,
  bg: undefined,
  bold: false,
  dim: false,
  italic: false,
  underline: false,
});

/** 应用一段 SGR 参数（分号分隔的数字序列）到状态 */
function applySgr(state: SgrState, paramStr: string): void {
  const params = paramStr.length ? paramStr.split(';').map((p) => parseInt(p, 10) || 0) : [0];
  for (let i = 0; i < params.length; i += 1) {
    const code = params[i];
    if (code === 0) {
      Object.assign(state, createState());
    } else if (code === 1) {
      state.bold = true;
    } else if (code === 2) {
      state.dim = true;
    } else if (code === 3) {
      state.italic = true;
    } else if (code === 4) {
      state.underline = true;
    } else if (code === 22) {
      state.bold = false;
      state.dim = false;
    } else if (code === 23) {
      state.italic = false;
    } else if (code === 24) {
      state.underline = false;
    } else if (code >= 30 && code <= 37) {
      state.fg = NORMAL_COLORS[code - 30];
    } else if (code === 38) {
      // 38;5;n 256 色 / 38;2;r;g;b 真彩
      if (params[i + 1] === 5) {
        state.fg = color256(params[i + 2]);
        i += 2;
      } else if (params[i + 1] === 2) {
        state.fg = `#${toHex(params[i + 2])}${toHex(params[i + 3])}${toHex(params[i + 4])}`;
        i += 4;
      }
    } else if (code === 39) {
      state.fg = undefined;
    } else if (code >= 40 && code <= 47) {
      state.bg = NORMAL_COLORS[code - 40];
    } else if (code === 48) {
      if (params[i + 1] === 5) {
        state.bg = color256(params[i + 2]);
        i += 2;
      } else if (params[i + 1] === 2) {
        state.bg = `#${toHex(params[i + 2])}${toHex(params[i + 3])}${toHex(params[i + 4])}`;
        i += 4;
      }
    } else if (code === 49) {
      state.bg = undefined;
    } else if (code >= 90 && code <= 97) {
      state.fg = BRIGHT_COLORS[code - 90];
    } else if (code >= 100 && code <= 107) {
      state.bg = BRIGHT_COLORS[code - 100];
    }
  }
}

// 匹配 SGR（ESC[...m，捕获参数）或其它 CSI 序列（整体丢弃）
// ANSI 转义序列本身必须匹配 ESC 控制符，属规则误报，行内豁免
// eslint-disable-next-line no-control-regex
const CSI_RE = /\u001b\[([0-9;]*)m|\u001b\[[0-9;?]*[A-Za-z]/g;

/**
 * 将含 ANSI 码的一行文本解析为带样式片段数组。
 * 无转义码时返回单一片段（不带样式），供调用方回退到默认色。
 */
export function parseAnsi(input: string): AnsiSegment[] {
  if (!input) {return [];}
  if (!input.includes('\u001b')) {return [{ text: input }];}

  const segments: AnsiSegment[] = [];
  const state = createState();
  let last = 0;
  let match: RegExpExecArray | null;

  const pushText = (text: string) => {
    if (!text) {return;}
    segments.push({
      text,
      fg: state.fg,
      bg: state.bg,
      bold: state.bold || undefined,
      dim: state.dim || undefined,
      italic: state.italic || undefined,
      underline: state.underline || undefined,
    });
  };

  CSI_RE.lastIndex = 0;
  // eslint-disable-next-line no-cond-assign
  while ((match = CSI_RE.exec(input)) !== null) {
    if (match.index > last) {pushText(input.slice(last, match.index));}
    // 第一捕获组存在表示这是 SGR 序列，需更新状态；否则为其它 CSI，忽略
    if (match[1] !== undefined) {applySgr(state, match[1]);}
    last = CSI_RE.lastIndex;
  }
  if (last < input.length) {pushText(input.slice(last));}
  return segments;
}

/** 去除文本中的所有 ANSI 转义序列（复制/下载纯文本用） */
export function stripAnsi(input: string): string {
  if (!input || !input.includes('\u001b')) {return input || '';}
  // eslint-disable-next-line no-control-regex
  return input.replace(/\u001b\[[0-9;?]*[A-Za-z]/g, '');
}

/** 片段 → 内联样式对象（无样式时返回空对象，交由 CSS 默认色处理） */
export function segmentStyle(seg: AnsiSegment): Record<string, string> {
  const style: Record<string, string> = {};
  if (seg.fg) {style.color = seg.fg;}
  if (seg.bg) {style['background-color'] = seg.bg;}
  if (seg.bold) {style['font-weight'] = 'bold';}
  if (seg.italic) {style['font-style'] = 'italic';}
  const deco: string[] = [];
  if (seg.underline) {deco.push('underline');}
  if (deco.length) {style['text-decoration'] = deco.join(' ');}
  if (seg.dim) {style.opacity = '0.6';}
  return style;
}
