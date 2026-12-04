<template>
  <div class="repo-page">
    <a-card class="general-card" :title="t('menu.repo.index')">
      <!-- 顶部：服务 + 分支/标签选择 + 对比入口 -->
      <div class="repo-toolbar">
        <a-space :size="12" wrap>
          <a-select
            v-model="serviceId"
            :placeholder="t('repo.servicePlaceholder')"
            :loading="servicesLoading"
            allow-search
            :style="{ width: '260px' }"
            @change="onServiceChange"
          >
            <a-option v-for="s in services" :key="s.id" :value="s.id">
              {{ s.displayName || s.name }}
            </a-option>
          </a-select>
          <a-radio-group
            v-model="refKind"
            type="button"
            size="small"
            @change="loadRefs(true)"
          >
            <a-radio value="branch">{{ t('repo.branches') }}</a-radio>
            <a-radio value="tag">{{ t('repo.tags') }}</a-radio>
          </a-radio-group>
          <a-select
            v-model="refName"
            :placeholder="t('repo.refPlaceholder')"
            :loading="refsLoading"
            allow-create
            allow-clear
            :style="{ width: '220px' }"
            @change="onRefChange"
          >
            <a-option v-for="r in refOptions" :key="r.name" :value="r.name">
              {{ r.name }}
            </a-option>
          </a-select>
          <a-tooltip :content="t('repo.refresh')">
            <a-button size="small" @click="loadRefs(true)">
              <template #icon><icon-refresh /></template>
            </a-button>
          </a-tooltip>
        </a-space>
        <a-button
          size="small"
          type="outline"
          :disabled="!serviceId"
          @click="openCompare"
        >
          <template #icon><icon-swap /></template>
          {{ t('repo.compare') }}
        </a-button>
      </div>

      <!-- 提交历史 -->
      <a-spin :loading="commitsLoading" class="repo-spin">
        <EmptyState
          v-if="!serviceId"
          :title="t('repo.emptyNoServiceTitle')"
          :description="t('repo.emptyNoServiceDesc')"
        />
        <EmptyState
          v-else-if="repoError"
          :title="t('repo.errorTitle')"
          :description="repoError"
        />
        <EmptyState
          v-else-if="!commitsLoading && commits.length === 0"
          :title="t('repo.emptyCommitsTitle')"
          :description="t('repo.emptyCommitsDesc')"
        />
        <div v-else class="commit-list">
          <div
            v-for="c in commits"
            :key="c.sha"
            class="commit-item"
            @click="openCommit(c)"
          >
            <div class="commit-main">
              <span class="commit-subject">{{ c.subject }}</span>
              <a-tag size="small" color="gray" class="commit-sha">{{
                c.shortSha
              }}</a-tag>
            </div>
            <div class="commit-meta">
              <span>{{ c.author }}</span>
              <span>{{ c.date }}</span>
            </div>
          </div>
          <div v-if="!commitsLoading && hasMore" class="commit-more">
            <a-button
              size="small"
              type="text"
              :loading="commitsLoading"
              @click="loadMore"
            >
              {{ t('repo.loadMore') }}
            </a-button>
          </div>
        </div>
      </a-spin>
    </a-card>

    <!-- 提交详情抽屉：提交信息 + 变更内容 -->
    <a-drawer
      v-model:visible="detailVisible"
      :title="t('repo.commitDetailTitle')"
      :width="860"
      :footer="false"
      unmount-on-close
    >
      <a-spin :loading="detailLoading" style="width: 100%">
        <template v-if="commitDetail">
          <a-descriptions
            :column="{ xs: 1, md: 2 }"
            size="medium"
            class="commit-info"
          >
            <a-descriptions-item :label="t('repo.colSha')">
              <a-link @click="copySha(commitDetail.sha)">{{
                commitDetail.sha
              }}</a-link>
            </a-descriptions-item>
            <a-descriptions-item :label="t('repo.colAuthor')">
              {{ commitDetail.author }} &lt;{{ commitDetail.email }}&gt;
            </a-descriptions-item>
            <a-descriptions-item :label="t('repo.colDate')">
              {{ commitDetail.date }}
            </a-descriptions-item>
            <a-descriptions-item :label="t('repo.colParents')">
              {{ commitDetail.parents }}
            </a-descriptions-item>
          </a-descriptions>
          <pre class="commit-message">{{ commitDetail.message }}</pre>
          <div class="diff-head">
            <span>{{ t('repo.changesTitle') }}</span>
            <a-button
              size="mini"
              type="text"
              @click="copyDiff(commitDetail.diff)"
            >
              {{ t('repo.copyDiff') }}
            </a-button>
          </div>
          <DiffView :patch="commitDetail.diff" />
        </template>
      </a-spin>
    </a-drawer>

    <!-- 分支/标签对比弹窗 -->
    <a-modal
      v-model:visible="compareVisible"
      :title="t('repo.compareTitle')"
      :width="900"
      :footer="false"
      unmount-on-close
      @before-open="initCompareRefs"
    >
      <a-space :size="12" class="compare-bar">
        <a-select
          v-model="compareFrom"
          :placeholder="t('repo.compareFrom')"
          :style="{ width: '220px' }"
        >
          <a-option v-for="r in allRefOptions" :key="r" :value="r">{{
            r
          }}</a-option>
        </a-select>
        <icon-arrow-right />
        <a-select
          v-model="compareTo"
          :placeholder="t('repo.compareTo')"
          :style="{ width: '220px' }"
        >
          <a-option v-for="r in allRefOptions" :key="r" :value="r">{{
            r
          }}</a-option>
        </a-select>
        <a-button
          type="primary"
          size="small"
          :loading="diffLoading"
          @click="loadCompare"
        >
          {{ t('repo.compareBtn') }}
        </a-button>
      </a-space>
      <a-spin :loading="diffLoading" style="width: 100%">
        <template v-if="compareDiff">
          <div class="diff-head">
            <span>{{
              t('repo.compareRange', {
                from: compareDiff.from.slice(0, 8),
                to: compareDiff.to.slice(0, 8),
              })
            }}</span>
            <a-button
              size="mini"
              type="text"
              @click="copyDiff(compareDiff.diff)"
            >
              {{ t('repo.copyDiff') }}
            </a-button>
          </div>
          <DiffView :patch="compareDiff.diff" />
        </template>
        <EmptyState
          v-else-if="!diffLoading"
          :title="t('repo.compareEmptyTitle')"
          :description="t('repo.compareEmptyDesc')"
        />
      </a-spin>
    </a-modal>
  </div>
</template>

<script lang="ts" setup>
  import { computed, ref, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import { copyToClipboard } from '@/utils/clipboard';
  import { listEnabledServices, type ServiceItem } from '@/api/service';
  import {
    fetchRepoRefs,
    fetchRepoCommits,
    fetchRepoCommit,
    fetchRepoDiff,
    type RepoRef,
    type RepoCommit,
    type RepoCommitDetail,
  } from '@/api/repo';
  import type { Id } from '@/api/id';
  import DiffView from './components/diff-view.vue';

  /**
   * 只读源码管理页：服务 → 分支/标签 → 提交历史 → 提交详情/diff。
   * 仓库来自服务流水线 git_checkout 配置，本页无任何写操作
   */
  const { t } = useI18n();

  // ---------- 服务与引用 ----------
  const services = ref<ServiceItem[]>([]);
  const servicesLoading = ref(false);
  const serviceId = ref<Id | undefined>(undefined);
  const refKind = ref<'branch' | 'tag'>('branch');
  const refName = ref<string | undefined>(undefined);
  const branches = ref<RepoRef[]>([]);
  const tags = ref<RepoRef[]>([]);
  const defaultBranch = ref('');
  const refsLoading = ref(false);

  const refOptions = computed(() =>
    refKind.value === 'branch' ? branches.value : tags.value
  );
  /** 对比用全量引用名（分支 + 标签） */
  const allRefOptions = computed(() =>
    [...branches.value, ...tags.value].map((r) => r.name)
  );

  const loadServices = async () => {
    servicesLoading.value = true;
    try {
      const res = await listEnabledServices();
      services.value = res.data || [];
    } finally {
      servicesLoading.value = false;
    }
  };

  // ---------- 提交历史 ----------
  const PAGE_SIZE = 50;
  const commits = ref<RepoCommit[]>([]);
  const commitsLoading = ref(false);
  const hasMore = ref(false);
  const repoError = ref('');

  const extractError = (e: unknown): string => {
    const data = (e as { response?: { data?: { msg?: string } } })?.response
      ?.data;
    if (data?.msg) {
      return data.msg;
    }
    return e instanceof Error ? e.message : String(e);
  };

  const loadCommits = async (append = false) => {
    if (!serviceId.value) {
      return;
    }
    commitsLoading.value = true;
    try {
      const limit = append ? commits.value.length + PAGE_SIZE : PAGE_SIZE;
      const res = await fetchRepoCommits(
        serviceId.value,
        refName.value || undefined,
        limit
      );
      commits.value = res.data?.commits || [];
      // 返回数量达到请求上限时可能还有更早提交
      hasMore.value = commits.value.length === limit;
      repoError.value = '';
    } catch (e) {
      repoError.value = extractError(e);
      if (!append) {
        commits.value = [];
      }
    } finally {
      commitsLoading.value = false;
    }
  };

  const loadMore = () => loadCommits(true);

  /** 切换引用后重新拉取提交历史（select change 事件参数与 loadCommits 的 append 形参无关） */
  const onRefChange = () => loadCommits();

  /** 拉取分支/标签（ls-remote 直查远端），失败展示原因 */
  const loadRefs = async (keepRef = false) => {
    if (!serviceId.value) {
      return;
    }
    const prevRef = refName.value;
    refsLoading.value = true;
    try {
      const res = await fetchRepoRefs(serviceId.value);
      branches.value = res.data?.branches || [];
      tags.value = res.data?.tags || [];
      defaultBranch.value = res.data?.defaultBranch || '';
      if (!keepRef) {
        refName.value = defaultBranch.value || branches.value[0]?.name;
      } else {
        refName.value = prevRef;
      }
      await loadCommits();
    } catch (e) {
      repoError.value = extractError(e);
    } finally {
      refsLoading.value = false;
    }
  };

  const onServiceChange = () => {
    repoError.value = '';
    commits.value = [];
    refName.value = undefined;
    loadRefs();
  };

  // ---------- 提交详情 ----------
  const detailVisible = ref(false);
  const detailLoading = ref(false);
  const commitDetail = ref<RepoCommitDetail | null>(null);

  const openCommit = async (c: RepoCommit) => {
    if (!serviceId.value) {
      return;
    }
    detailVisible.value = true;
    detailLoading.value = true;
    commitDetail.value = null;
    try {
      const res = await fetchRepoCommit(serviceId.value, c.sha);
      commitDetail.value = res.data || null;
    } catch (e) {
      Message.error(extractError(e));
      detailVisible.value = false;
    } finally {
      detailLoading.value = false;
    }
  };

  // ---------- 分支/标签对比 ----------
  const compareVisible = ref(false);
  const compareFrom = ref<string | undefined>(undefined);
  const compareTo = ref<string | undefined>(undefined);
  const compareDiff = ref<{ from: string; to: string; diff: string } | null>(
    null
  );
  const diffLoading = ref(false);

  const openCompare = () => {
    compareVisible.value = true;
  };

  /** 打开对比弹窗时预填默认分支 */
  const initCompareRefs = () => {
    compareDiff.value = null;
    if (!compareFrom.value) {
      compareFrom.value = defaultBranch.value || branches.value[0]?.name;
    }
    if (!compareTo.value) {
      compareTo.value = branches.value.find(
        (r) => r.name !== compareFrom.value
      )?.name;
    }
  };

  const loadCompare = async () => {
    if (!serviceId.value || !compareFrom.value || !compareTo.value) {
      Message.warning(t('repo.compareSelectBoth'));
      return;
    }
    diffLoading.value = true;
    try {
      const res = await fetchRepoDiff(
        serviceId.value,
        compareFrom.value,
        compareTo.value
      );
      compareDiff.value = res.data || null;
    } catch (e) {
      Message.error(extractError(e));
    } finally {
      diffLoading.value = false;
    }
  };

  // ---------- 复制 ----------
  const copyText = async (text: string) => {
    try {
      await copyToClipboard(text);
      Message.success(t('repo.copySuccess'));
    } catch {
      Message.error(t('repo.copyFailed'));
    }
  };
  const copySha = (sha: string) => copyText(sha);
  const copyDiff = (patch: string) => copyText(patch);

  onMounted(() => {
    loadServices();
  });
</script>

<style scoped lang="less">
  .repo-toolbar {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 16px;
  }

  .repo-spin {
    display: block;
    width: 100%;
  }

  .commit-list {
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .commit-item {
    padding: 12px 16px;
    background: var(--color-bg-2);
    border: 1px solid var(--color-border-2);
    border-radius: 4px;
    cursor: pointer;
    transition: box-shadow 0.2s, border-color 0.2s;

    &:hover {
      border-color: rgb(var(--primary-6));
      box-shadow: 0 2px 8px rgb(0 0 0 / 8%);
    }

    .commit-main {
      display: flex;
      gap: 8px;
      align-items: center;
    }

    .commit-subject {
      font-weight: 500;
    }

    .commit-sha {
      flex-shrink: 0;
      font-family: monospace;
    }

    .commit-meta {
      display: flex;
      gap: 12px;
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .commit-more {
    padding: 4px 0 12px;
    text-align: center;
  }

  .commit-info {
    margin-bottom: 12px;
  }

  .commit-message {
    margin: 0 0 16px;
    padding: 12px;
    font-family: inherit;
    white-space: pre-wrap;
    word-break: break-word;
    background: var(--color-fill-1);
    border-radius: 4px;
  }

  .diff-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
    font-weight: 500;
  }

  .compare-bar {
    display: flex;
    align-items: center;
    margin-bottom: 16px;
  }
</style>
