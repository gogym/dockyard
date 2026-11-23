import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { copyToClipboard } from './clipboard';

/**
 * 复制工具的用例：node 环境没有真实 DOM，navigator/window/document 全部按需打桩。
 */
describe('copyToClipboard', () => {
  const bodyNodes: unknown[] = [];
  const documentStub = {
    createElement: () => ({
      value: '',
      style: {},
      select: vi.fn(),
    }),
    body: {
      appendChild: (node: unknown) => bodyNodes.push(node),
      removeChild: (node: unknown) => {
        const at = bodyNodes.indexOf(node);
        if (at >= 0) {
          bodyNodes.splice(at, 1);
        }
      },
    },
    execCommand: vi.fn(() => true),
  };

  beforeEach(() => {
    bodyNodes.length = 0;
    documentStub.execCommand = vi.fn(() => true);
    vi.stubGlobal('document', documentStub);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('安全上下文优先走 Clipboard API', async () => {
    const writeText = vi.fn(async () => undefined);
    vi.stubGlobal('navigator', { clipboard: { writeText } });
    vi.stubGlobal('window', { isSecureContext: true });

    await expect(copyToClipboard('abc')).resolves.toBeUndefined();
    expect(writeText).toHaveBeenCalledWith('abc');
    expect(documentStub.execCommand).not.toHaveBeenCalled();
  });

  it('非安全上下文回退临时 textarea，用完即摘除', async () => {
    vi.stubGlobal('navigator', {});
    vi.stubGlobal('window', { isSecureContext: false });

    await copyToClipboard('abc');
    expect(documentStub.execCommand).toHaveBeenCalledWith('copy');
    expect(bodyNodes).toHaveLength(0);
  });

  it('Clipboard API 被拒绝时降级而非报错', async () => {
    const writeText = vi.fn(async () => {
      throw new Error('NotAllowedError');
    });
    vi.stubGlobal('navigator', { clipboard: { writeText } });
    vi.stubGlobal('window', { isSecureContext: true });

    await expect(copyToClipboard('abc')).resolves.toBeUndefined();
    expect(documentStub.execCommand).toHaveBeenCalledWith('copy');
  });

  it('两条路径都不可用时向上抛，由调用方提示失败', async () => {
    vi.stubGlobal('navigator', {});
    vi.stubGlobal('window', { isSecureContext: false });
    documentStub.execCommand = vi.fn(() => {
      throw new Error('execCommand unsupported');
    });

    await expect(copyToClipboard('abc')).rejects.toThrow();
  });
});
