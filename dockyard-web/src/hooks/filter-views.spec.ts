import { beforeEach, describe, expect, it } from 'vitest';
import { useFilterViews } from './filter-views';

interface TestView {
  name: string;
  status?: string;
}

const KEY = 'dy-test-filter-views';

describe('useFilterViews', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('无存储时视图为空', () => {
    const { views } = useFilterViews<TestView>({ storageKey: KEY });
    expect(views.value).toEqual([]);
  });

  it('upsert 写入并持久化，新条目置顶', () => {
    const first = useFilterViews<TestView>({ storageKey: KEY });
    first.upsert({ name: 'a', status: 'failed' });
    first.upsert({ name: 'b', status: 'running' });
    expect(first.views.value.map((v) => v.name)).toEqual(['b', 'a']);
    expect(JSON.parse(localStorage.getItem(KEY)!)).toEqual([
      { name: 'b', status: 'running' },
      { name: 'a', status: 'failed' },
    ]);
  });

  it('同名覆盖而非追加', () => {
    const { views, upsert } = useFilterViews<TestView>({ storageKey: KEY });
    upsert({ name: 'a', status: 'failed' });
    upsert({ name: 'a', status: 'running' });
    expect(views.value).toEqual([{ name: 'a', status: 'running' }]);
  });

  it('超出上限时丢弃最旧条目', () => {
    const { views, upsert } = useFilterViews<TestView>({
      storageKey: KEY,
      max: 3,
    });
    ['a', 'b', 'c', 'd'].forEach((name) => upsert({ name }));
    expect(views.value.map((v) => v.name)).toEqual(['d', 'c', 'b']);
  });

  it('remove 删除并持久化', () => {
    const { views, upsert, remove } = useFilterViews<TestView>({
      storageKey: KEY,
    });
    upsert({ name: 'a' });
    upsert({ name: 'b' });
    remove('a');
    expect(views.value.map((v) => v.name)).toEqual(['b']);
    expect(JSON.parse(localStorage.getItem(KEY)!)).toEqual([{ name: 'b' }]);
  });

  it('pick 按名称取回快照，未命中返回 undefined', () => {
    const { upsert, pick } = useFilterViews<TestView>({ storageKey: KEY });
    upsert({ name: 'a', status: 'failed' });
    expect(pick('a')).toEqual({ name: 'a', status: 'failed' });
    expect(pick('missing')).toBeUndefined();
    // 下拉清空时传的是 undefined，不应误命中无名条目
    expect(pick(undefined)).toBeUndefined();
  });

  it('重新实例化时从存储恢复', () => {
    useFilterViews<TestView>({ storageKey: KEY }).upsert({
      name: 'a',
      status: 'failed',
    });
    const restored = useFilterViews<TestView>({ storageKey: KEY });
    expect(restored.views.value).toEqual([{ name: 'a', status: 'failed' }]);
  });

  it('脏数据逐项丢弃：无名称条目与非法 JSON 均回退空集', () => {
    localStorage.setItem(
      KEY,
      JSON.stringify([{ name: 'ok' }, { status: 'failed' }, null])
    );
    expect(useFilterViews<TestView>({ storageKey: KEY }).views.value).toEqual([
      { name: 'ok' },
    ]);

    localStorage.setItem(KEY, '{not json');
    expect(useFilterViews<TestView>({ storageKey: KEY }).views.value).toEqual(
      []
    );
  });
});
