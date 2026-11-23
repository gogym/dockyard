<template>
  <div class="diff-view">
    <div v-if="!lines.length" class="diff-empty">{{ t('repo.diffEmpty') }}</div>
    <pre v-else class="diff-pre"><span
      v-for="(line, idx) in lines"
      :key="idx"
      class="diff-line"
      :class="line.kind"
    >{{ line.text }}
</span></pre>
  </div>
</template>

<script lang="ts" setup>
  import { computed } from 'vue';
  import { useI18n } from 'vue-i18n';

  /** 统一 diff 渲染：按行着色（+/header/hunk），纯前端无依赖 */
  const props = defineProps<{ patch: string }>();
  const { t } = useI18n();

  interface DiffLine {
    kind: 'add' | 'del' | 'hunk' | 'file' | 'ctx';
    text: string;
  }

  const lines = computed<DiffLine[]>(() => {
    if (!props.patch) {return [];}
    return props.patch.split('\n').filter((l, i, arr) => !(l === '' && i === arr.length - 1)).map((text) => {
      let kind: DiffLine['kind'] = 'ctx';
      if (text.startsWith('diff --git') || text.startsWith('index ') || text.startsWith('--- ') || text.startsWith('+++ ')) {
        kind = 'file';
      } else if (text.startsWith('@@')) {
        kind = 'hunk';
      } else if (text.startsWith('+')) {
        kind = 'add';
      } else if (text.startsWith('-')) {
        kind = 'del';
      }
      return { kind, text };
    });
  });
</script>

<style scoped lang="less">
  .diff-view {
    border: 1px solid var(--color-border-2);
    border-radius: 4px;
    overflow: hidden;
  }

  .diff-empty {
    padding: 24px;
    text-align: center;
    color: var(--color-text-3);
  }

  .diff-pre {
    margin: 0;
    padding: 8px 0;
    overflow: auto;
    max-height: 60vh;
    font-family: 'JetBrains Mono', Consolas, monospace;
    font-size: 12px;
    line-height: 1.6;
    background: var(--color-fill-1);
  }

  .diff-line {
    display: block;
    padding: 0 12px;
    white-space: pre-wrap;
    word-break: break-all;

    &.add {
      background: rgba(var(--green-3), 0.35);
      color: var(--color-text-1);
    }

    &.del {
      background: rgba(var(--red-3), 0.35);
      color: var(--color-text-1);
    }

    &.hunk {
      background: rgba(var(--arcoblue-3), 0.25);
      color: rgb(var(--arcoblue-6));
    }

    &.file {
      color: rgb(var(--purple-6));
      font-weight: 500;
    }
  }
</style>
