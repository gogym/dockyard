import { describe, expect, it } from 'vitest';
import { PROXY_URL_PATTERN } from './proxy-rule';

/**
 * 代理校验规则的行为锁定。
 *
 * 这些判定结果不是凭空写的，是拿 jshell 跑后端 CommandValidator.PROXY_URL_REGEX
 * 逐条实测出来的，前后端必须给出同样的答案：一旦这里放宽，用户就能保存一个
 * 表单说「没问题」、后端 400、构建阶段再炸掉的地址；一旦收紧，则会拦住本来可用的代理。
 * 后端常量改动时，请同步重跑一次对照并更新本表。
 */
describe('出网代理地址校验', () => {
  it.each([
    'http://127.0.0.1:7890',
    'http://127.0.0.1:7890/',
    'http://192.168.1.10:7890',
    'https://proxy.internal',
    // 容器里访问宿主机代理的写法，必须放行
    'http://host.docker.internal:7890',
    // 带凭据的代理同样受支持（git 侧与 JGit 侧都实现了）
    'http://user:pass@proxy.internal:3128',
    'http://user:pass-1.2@proxy.internal:3128',
    'http://u1:pass.1_2+3=~@h.example.com:3128',
    // 留空 = 直连
    ''
  ])('接受 %s', (value) => {
    expect(PROXY_URL_PATTERN.test(value)).toBe(true);
  });

  it.each([
    'socks5://127.0.0.1:1080',
    '127.0.0.1:7890',
    'http://proxy.internal:123456',
    'http://user:pass@host:port',
    'http://a b:7890',
    'http://a;p:1@h',
    'http://a|b.example.com',
    'http://a$(whoami).example.com',
    'http://a`id`.example.com',
    'http://a&&b.example.com',
    'http://ho"st.example.com',
    // cmd 在双引号内仍会展开 %VAR%，所以 % 一律拒绝
    'http://proxy%2.example.com',
    'http://host;a'
  ])('拒绝 %s', (value) => {
    expect(PROXY_URL_PATTERN.test(value)).toBe(false);
  });

  // 帮助文案里的示例地址只是示意，端口必须是数字，别把它当成合法输入
  it('文案示例 host:port 本身不是合法值', () => {
    expect(PROXY_URL_PATTERN.test('http://user:pass@host:port')).toBe(false);
    expect(PROXY_URL_PATTERN.test('http://user:pass@host:3128')).toBe(true);
  });
});
