import { baseCompile } from '@intlify/message-compiler';
import { createI18n } from 'vue-i18n';
import { describe, expect, it } from 'vitest';
import zhCN from '@/locale/zh-CN';
import enUS from '@/locale/en-US';

/**
 * 文案语法守卫：每条 locale 文案都必须能被 vue-i18n 的消息编译器接受。
 *
 * 背景：消息格式里 @ 是链接消息语法（@:key），裸露的 @ 后面跟非法字符时编译器报
 * 「Invalid linked format」。开发模式下只 warn 并把原文渲染出来，生产构建里则抛 SyntaxError，
 * 正在渲染的组件整块空白（服务详情抽屉空白就是这么产生的），所以这类文案错误必须在构建前拦住。
 *
 * 实现上直接用 baseCompile 并把错误通过 onError 收上来：不传 onError 时，dev 形态下 tokenizer
 * 的错误只进了编译器内部队列既不抛也不打印，用例会假通过。
 */
type Messages = Record<string, unknown>;

/** 递归收集 叶子键名 -> 文案 */
function flatten(value: unknown, prefix: string, out: Map<string, string>) {
  if (typeof value === 'string') {
    out.set(prefix, value);
    return;
  }
  if (Array.isArray(value)) {
    value.forEach((item, index) => flatten(item, `${prefix}.${index}`, out));
    return;
  }
  if (value && typeof value === 'object') {
    Object.entries(value as Messages).forEach(([key, item]) =>
      flatten(item, prefix ? `${prefix}.${key}` : key, out)
    );
  }
}

/** 单条文案的编译问题（error / warning 都计），无问题返回空数组 */
function compileErrors(text: string): string[] {
  const issues: string[] = [];
  baseCompile(text, {
    onError: (e) => issues.push(`error: ${e.message}`),
    // 生产构建里 warning 同样会抛出，不能放过；CompileWarn 不是 Error，形参交由编译器推断
    onWarn: (w) => issues.push(`warn: ${w.message}`),
  });
  return issues;
}

function findBrokenMessages(messages: Messages): string[] {
  const entries = new Map<string, string>();
  flatten(messages, '', entries);
  const broken: string[] = [];
  entries.forEach((text, key) => {
    compileErrors(text).forEach((issue) => broken.push(`${key}: ${issue}`));
  });
  return broken;
}

describe('locale 文案的 vue-i18n 消息语法', () => {
  it('zh-CN 每条文案都能被编译器接受', () => {
    expect(findBrokenMessages(zhCN)).toEqual([]);
  });

  it('en-US 每条文案都能被编译器接受', () => {
    expect(findBrokenMessages(enUS)).toEqual([]);
  });

  it('裸露的 @ 会被上报（守卫本身有效的哨兵）', () => {
    // 文案里罗列合法字符集（如 ._-/:@+,）是高频踩坑写法：@ 必须转义成 {'@'}
    expect(compileErrors('值仅允许字母及 ._-/:@+,=~%')).not.toHaveLength(0);
    expect(compileErrors("值仅允许字母及 ._-/:{'@'}+,=~%")).toEqual([]);
  });

  it('转义后仍渲染出字面量，没有把 @ 和花括号吞掉', () => {
    const i18n = createI18n({
      legacy: false,
      locale: 'zh-CN',
      fallbackLocale: 'zh-CN',
      messages: { 'zh-CN': zhCN as Record<string, string> },
    });
    const { t } = i18n.global as unknown as { t: (key: string) => string };
    expect(t('serviceList.variablesHint')).toContain('._-/:@+,=~%');
    // eslint-disable-next-line no-template-curly-in-string
    expect(t('serviceList.variablesHint')).toContain('${KEY}');
    expect(t('serviceList.scriptCommandsHint')).toContain(
      '[{"command":"systemctl restart nginx"}]'
    );
    // 代理示例地址：{'@'} 要还原成字面 @，既不能丢也不能留下多余的转义反斜杠
    expect(t('serverList.proxyHint')).toContain('http://user:pass@host:port');
    // 发起部署 Profile 说明：${PROFILE} 要原样呈现，不能被当成命名插值吃掉
    // eslint-disable-next-line no-template-curly-in-string
    expect(t('deployList.profileHint')).toContain('${PROFILE}');
  });
});
