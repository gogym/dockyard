import { describe, expect, it } from 'vitest';
import { sha256Hex } from './password';

// 期望值均由 Node crypto（UTF-8 编码）生成的标准 SHA-256 摘要校准
describe('sha256Hex', () => {
  it('标准测试向量', () => {
    expect(sha256Hex('')).toBe(
      'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855'
    );
    expect(sha256Hex('abc')).toBe(
      'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad'
    );
    expect(sha256Hex('hello')).toBe(
      '2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824'
    );
  });

  it('多字节字符（UTF-8 编码）', () => {
    expect(sha256Hex('中文')).toBe(
      '72726d8818f693066ceb69afa364218b692e62ea92b385782363780f47529c21'
    );
  });

  it('长输入（跨多个 512 位块）', () => {
    // 'a' 重复 1000 次
    expect(sha256Hex('a'.repeat(1000))).toBe(
      '41edece42d63e8d9bf515a9ba6932e1c20cbc9f5a5d134645adb5db1b9737ea3'
    );
  });

  it('输出为 64 位小写十六进制', () => {
    const hex = sha256Hex('anything');
    expect(hex).toMatch(/^[0-9a-f]{64}$/);
  });

  it('确定性：同输入同输出', () => {
    expect(sha256Hex('a-plain-password')).toBe(sha256Hex('a-plain-password'));
  });
});
