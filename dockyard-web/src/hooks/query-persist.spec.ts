import { nextTick, reactive } from 'vue';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import useQueryPersist from './query-persist';

describe('useQueryPersist', () => {
  beforeEach(() => {
    // sessionStorage 跨用例共享，避免前一个用例的持久化数据干扰恢复逻辑
    sessionStorage.clear();
  });

  it('从 sessionStorage 恢复条件并触发 onRestored', () => {
    sessionStorage.setItem(
      'dy-query:deploy.list',
      JSON.stringify({ envId: 1, keyword: 'gateway' })
    );
    const onRestored = vi.fn();
    const query = reactive({ envId: null as number | null, keyword: '' });
    useQueryPersist('deploy.list', query, { onRestored });
    expect(query.envId).toBe(1);
    expect(query.keyword).toBe('gateway');
    expect(onRestored).toHaveBeenCalledTimes(1);
  });

  it('条件变化时防抖写入 sessionStorage', async () => {
    const query = reactive({ keyword: '' });
    useQueryPersist('deploy.list', query);
    query.keyword = 'nginx';
    await nextTick();
    expect(
      JSON.parse(sessionStorage.getItem('dy-query:deploy.list') || '{}')
    ).toEqual({ keyword: 'nginx' });
  });

  it('enabled=false 时既不恢复也不监听', async () => {
    sessionStorage.setItem('dy-query:deploy.list', JSON.stringify({ keyword: 'old' }));
    const query = reactive({ keyword: '' });
    useQueryPersist('deploy.list', query, { enabled: false });
    expect(query.keyword).toBe('');
    query.keyword = 'new';
    await nextTick();
    // 未写入
    expect(
      JSON.parse(sessionStorage.getItem('dy-query:deploy.list') || '{}')
    ).toEqual({ keyword: 'old' });
  });

  it('存储内容损坏时忽略并使用默认条件', () => {
    sessionStorage.setItem('dy-query:broken', '{invalid json');
    const query = reactive({ page: 1 });
    expect(() => useQueryPersist('broken', query)).not.toThrow();
    expect(query.page).toBe(1);
  });

  it('无历史数据时不触发 onRestored', () => {
    const onRestored = vi.fn();
    const query = reactive({ page: 1 });
    useQueryPersist('fresh', query, { onRestored });
    expect(onRestored).not.toHaveBeenCalled();
    expect(sessionStorage.getItem('dy-query:fresh')).toBeNull();
  });
});
