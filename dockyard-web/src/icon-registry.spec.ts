// 图标名守卫：模板里写的每个图标标签，以及配置项 icon: 'icon-xxx'，都必须是
// @arco-design/web-vue 实际提供、且由 main.ts 的 app.use(ArcoVueIcon) 全局注册的名字。
//
// 为什么要自动化：这类错误 vite build 完全不报，只在运行时打一条
// "Failed to resolve component" 警告，图标位置直接渲染成空白，
// 警告里给出的行号还是渲染函数经 sourcemap 映射的位置（跟源码对不上），人肉排查很费时。
// 本文件就是这么抓出 icon-bell 与 icon-diff 的——Arco 并没有这两个图标，
// 对应语义实际叫 icon-notification 与 icon-swap。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const srcDir = fileURLToPath(new URL('.', import.meta.url));
const iconDir = fileURLToPath(
  new URL('../node_modules/@arco-design/web-vue/es/icon', import.meta.url)
);

function collectFiles(dir: string, out: string[] = []): string[] {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      collectFiles(full, out);
    } else if (/\.(vue|ts)$/.test(entry.name)) {
      // 跳过用例自身：注释里带着会被正则匹到的示例图标名
      if (!/\.spec\.ts$/.test(entry.name)) {
        out.push(full);
      }
    }
  }
  return out;
}

// Arco 的图标目录每个名字一个文件夹（icon-notification 等）
const available = new Set(
  fs
    .readdirSync(iconDir, { withFileTypes: true })
    .filter((entry) => entry.isDirectory())
    .map((entry) => entry.name)
);

// 模板标签 + 属性赋值两种写法。刻意不扫通用字符串字面量：
// :class="{ 'icon-rotate': loading }" 里的 icon-rotate 是 CSS 类名，扫进来只会误报。
const TAG = /<icon-([a-z0-9]+(?:-[a-z0-9]+)*)[\s/>]/g;
const PROP = /\bicon:\s*['"`](icon-[a-z0-9]+(?:-[a-z0-9]+)*)['"`]/g;

function usedIcons(): { name: string; where: string }[] {
  const hits: { name: string; where: string }[] = [];
  for (const file of collectFiles(srcDir)) {
    const lines = fs.readFileSync(file, 'utf8').split(/\r?\n/);
    lines.forEach((line, index) => {
      const where = `${path.relative(srcDir, file)}:${index + 1}`;
      for (const m of line.matchAll(TAG)) {
        hits.push({ name: `icon-${m[1]}`, where });
      }
      for (const m of line.matchAll(PROP)) {
        hits.push({ name: m[1], where });
      }
    });
  }
  return hits;
}

describe('图标名必须已在 ArcoVueIcon 中注册', () => {
  const hits = usedIcons();

  it('确实扫到了图标引用（扫描规则失效时不要假通过）', () => {
    expect(hits.length).toBeGreaterThan(50);
  });

  it('全局注册的图标清单非空（依赖缺失时不要假通过）', () => {
    expect(available.size).toBeGreaterThan(50);
  });

  it('每个用到的图标名都存在', () => {
    const broken = hits
      .filter((hit) => !available.has(hit.name))
      .map((hit) => `${hit.where}  ${hit.name}`);
    expect(broken).toEqual([]);
  });
});
