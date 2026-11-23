import { nextTick, reactive } from 'vue';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useFormDraft } from './form-draft';

describe('useFormDraft', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('attach 新 key：无历史草稿返回 null', () => {
    const model = reactive({ name: '' });
    const draft = useFormDraft(model, { delay: 100 });
    expect(draft.attach('service.create')).toBeNull();
    expect(draft.hasDraft.value).toBe(false);
  });

  it('内容变化后防抖写入 localStorage', async () => {
    const model = reactive({ name: '' });
    const draft = useFormDraft(model, { delay: 100 });
    draft.attach('service.create');
    model.name = 'gateway';
    // fake timers 不会冲刷微任务，先等 watcher 触发再推进计时器
    await nextTick();
    vi.advanceTimersByTime(50);
    expect(localStorage.getItem('formDraft.service.create')).toBeNull();
    vi.advanceTimersByTime(60);
    expect(JSON.parse(localStorage.getItem('formDraft.service.create')!)).toEqual({
      name: 'gateway',
    });
  });

  it('attach 已有草稿的 key：返回草稿内容并标记 hasDraft', () => {
    localStorage.setItem('formDraft.service.edit.12', JSON.stringify({ name: 'old' }));
    const model = reactive({ name: '' });
    const draft = useFormDraft(model);
    const existing = draft.attach('service.edit.12');
    expect(existing).toEqual({ name: 'old' });
    expect(draft.hasDraft.value).toBe(true);
  });

  it('restore 用草稿覆盖表单并复位 hasDraft', () => {
    const model = reactive({ name: '' });
    const draft = useFormDraft(model);
    draft.attach('service.edit.12');
    draft.restore({ name: 'restored' });
    expect(model.name).toBe('restored');
    expect(draft.hasDraft.value).toBe(false);
  });

  it('restore 传 null 时仅复位状态', () => {
    const model = reactive({ name: 'current' });
    const draft = useFormDraft(model);
    draft.attach('k');
    draft.restore(null);
    expect(model.name).toBe('current');
    expect(draft.hasDraft.value).toBe(false);
  });

  it('clear 移除草稿并取消未落盘的写入', async () => {
    const model = reactive({ name: '' });
    const draft = useFormDraft(model, { delay: 100 });
    draft.attach('service.create');
    model.name = 'draft';
    await nextTick();
    draft.clear();
    vi.advanceTimersByTime(200);
    expect(localStorage.getItem('formDraft.service.create')).toBeNull();
    expect(draft.hasDraft.value).toBe(false);
  });

  it('detach 落盘未写入的改动并停止监听', async () => {
    const model = reactive({ name: '' });
    const draft = useFormDraft(model, { delay: 100 });
    draft.attach('service.create');
    model.name = 'pending';
    await nextTick();
    draft.detach();
    expect(JSON.parse(localStorage.getItem('formDraft.service.create')!)).toEqual({
      name: 'pending',
    });
    // 停止监听后再变化不再写入
    model.name = 'after';
    vi.advanceTimersByTime(200);
    expect(JSON.parse(localStorage.getItem('formDraft.service.create')!)).toEqual({
      name: 'pending',
    });
  });

  it('连续 attach 切换 key：前一份草稿落盘后绑定新 key', async () => {
    const model = reactive({ name: '' });
    const draft = useFormDraft(model, { delay: 100 });
    draft.attach('a');
    model.name = 'for-a';
    await nextTick();
    draft.attach('b');
    // 切换 key 时旧改动已同步落盘
    expect(JSON.parse(localStorage.getItem('formDraft.a')!)).toEqual({ name: 'for-a' });
    model.name = 'for-b';
    await nextTick();
    vi.advanceTimersByTime(150);
    expect(JSON.parse(localStorage.getItem('formDraft.b')!)).toEqual({ name: 'for-b' });
  });
});
