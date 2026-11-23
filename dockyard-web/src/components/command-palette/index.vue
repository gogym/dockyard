<template>
  <!-- 顶栏触发图标：点击或 Ctrl/Cmd + K 打开 -->
  <a-tooltip :content="`${t('commandPalette.trigger')} (Ctrl/⌘ K)`">
    <span class="header-icon cmd-toggle" @click="open">
      <icon-search />
    </span>
  </a-tooltip>

  <Teleport to="body">
    <div v-if="visible" class="cmd-overlay" @click.self="close">
      <div class="cmd-panel">
        <a-input
          ref="inputRef"
          v-model="keyword"
          size="large"
          :placeholder="t('commandPalette.placeholder')"
          class="cmd-input"
          allow-clear
          @keydown="onKeydown"
        >
          <template #prefix><icon-search /></template>
        </a-input>

        <div class="cmd-list">
          <template v-if="rows.length">
            <template v-for="row in rows" :key="row.key">
              <div v-if="row.type === 'header'" class="cmd-group-title">
                {{ row.label }}
              </div>
              <div
                v-else
                :id="`cmd-item-${row.index}`"
                class="cmd-item"
                :class="{ 'cmd-item-active': row.index === activeIndex }"
                @click="runCommand(row.cmd)"
                @mouseenter="activeIndex = row.index!"
              >
                <span class="cmd-item-icon">
                  <component
                    :is="renderIcon(row.cmd?.icon)"
                    v-if="row.cmd?.icon"
                  />
                </span>
                <span class="cmd-item-title">{{ row.cmd?.title }}</span>
                <span class="cmd-item-hint">{{ row.cmd?.hint }}</span>
                <icon-arrow-right class="cmd-item-arrow" />
              </div>
            </template>
          </template>
          <div v-else class="cmd-empty">{{ t('commandPalette.empty') }}</div>
        </div>

        <div class="cmd-footer">{{ t('commandPalette.hint') }}</div>
      </div>
    </div>
  </Teleport>
</template>

<script setup lang="ts">
  /**
   * 全局命令面板：Ctrl/Cmd + K 唤起，支持页面跳转与快捷操作（首页、主题）。
   * 页面项来自 useMenuTree（已按权限过滤），动态图标与菜单共用 renderIcon。
   */
  import {
    ref,
    computed,
    watch,
    nextTick,
    onMounted,
    onUnmounted,
    h,
  } from 'vue';
  import { useRouter } from 'vue-router';
  import { useI18n } from 'vue-i18n';
  import { Modal } from '@arco-design/web-vue';
  import { useAppStore } from '@/store';
  import useThemes from '@/hooks/themes';
  import useMenuTree from '@/components/menu/use-menu-tree';
  import { renderIcon } from '@/utils/render-icon';
  import { pageTasks } from '@/api/deploy';
  import { pageServices } from '@/api/service';
  import { pageServers } from '@/api/server';

  interface Command {
    key: string;
    title: string;
    group: 'page' | 'action' | 'entity';
    icon?: string;
    name?: string | symbol;
    hint?: string;
    run?: () => void;
  }

  interface Row {
    type: 'header' | 'item';
    key: string;
    label?: string;
    cmd?: Command;
    index?: number;
  }

  const router = useRouter();
  const { t } = useI18n();
  const { menuTree } = useMenuTree();
  const appStore = useAppStore();
  const { isDark } = useThemes();

  const visible = ref(false);
  const keyword = ref('');
  const activeIndex = ref(0);
  const inputRef = ref<{ focus: () => void } | null>(null);
  // 实体搜索结果（任务/服务/服务器），随关键字防抖拉取
  const entityCommands = ref<Command[]>([]);
  let searchTimer: ReturnType<typeof setTimeout> | null = null;

  /** 切换明暗主题并持久化（与顶栏行为一致） */
  const toggleTheme = () => {
    const next = !isDark.value;
    appStore.toggleTheme(next);
    localStorage.setItem('arco-theme', next ? 'dark' : 'light');
  };

  /** 展平菜单树为叶子页面命令，继承顶层图标 */
  const pageCommands = computed<Command[]>(() => {
    const out: Command[] = [];
    function travel(nodes: any[], parentIcon: string) {
      nodes.forEach((node) => {
        const icon = node?.meta?.icon || parentIcon;
        const children = node?.children || [];
        if (children.length) {
          travel(children, icon);
        } else if (node?.name) {
          const localeKey = node?.meta?.locale as string | undefined;
          let title = localeKey ? t(localeKey) : '';
          if (localeKey && title === localeKey) {
            title = (node?.meta?.title as string) || localeKey;
          }
          let hint = '';
          try {
            hint = router.resolve({ name: node.name as string }).path;
          } catch {
            hint = node?.path || '';
          }
          out.push({
            key: `page:${String(node.name)}`,
            title: title || String(node.name),
            group: 'page',
            icon: icon || 'icon-apps',
            name: node.name,
            hint,
          });
        }
      });
    }
    travel(menuTree.value as any[], '');
    return out;
  });

  /** 快捷键清单（与 default-layout 注册的全局快捷键保持同步） */
  const shortcutRows = computed(() => [
    { combo: 'Ctrl / ⌘ + K', desc: t('commandPalette.shortcut.palette') },
    {
      combo: 'Ctrl / ⌘ + Shift + D',
      desc: t('commandPalette.shortcut.deploy'),
    },
    { combo: 'Ctrl / ⌘ + Alt + R', desc: t('commandPalette.shortcut.refresh') },
    {
      combo: 'Ctrl / ⌘ + Shift + N',
      desc: t('commandPalette.shortcut.notice'),
    },
    { combo: 'Alt + 1~9', desc: t('commandPalette.shortcut.tab') },
  ]);

  /** 弹窗展示全局快捷键清单 */
  const showShortcuts = () => {
    Modal.info({
      title: t('commandPalette.action.shortcuts'),
      hideCancel: true,
      content: () =>
        h(
          'div',
          { style: 'display:flex;flex-direction:column;gap:10px;' },
          shortcutRows.value.map((row) =>
            h('div', { style: 'display:flex;align-items:center;gap:12px;' }, [
              h(
                'code',
                {
                  style:
                    'min-width:170px;padding:2px 8px;font-size:12px;background:var(--color-fill-2);border-radius:4px;',
                },
                row.combo
              ),
              h('span', { style: 'font-size:13px;' }, row.desc),
            ])
          )
        ),
    });
  };

  const actionCommands = computed<Command[]>(() => [
    {
      key: 'action:home',
      title: t('commandPalette.action.home'),
      group: 'action',
      icon: 'icon-home',
      run: () => router.push({ path: '/' }),
    },
    {
      key: 'action:deploy',
      title: t('commandPalette.action.deploy'),
      group: 'action',
      icon: 'icon-launch',
      run: () =>
        router.push({ path: '/deploy/list', query: { action: 'create' } }),
    },
    {
      key: 'action:monitor',
      title: t('commandPalette.action.monitor'),
      group: 'action',
      icon: 'icon-computer',
      run: () =>
        router.push({ path: '/server/list', query: { monitor: 'auto' } }),
    },
    {
      key: 'action:report',
      title: t('commandPalette.action.report'),
      group: 'action',
      icon: 'icon-bar-chart',
      run: () => router.push({ path: '/deploy/report' }),
    },
    {
      key: 'action:approvals',
      title: t('commandPalette.action.approvals'),
      group: 'action',
      icon: 'icon-safe',
      run: () => router.push({ path: '/deploy/approvals' }),
    },
    {
      key: 'action:createService',
      title: t('commandPalette.action.createService'),
      group: 'action',
      icon: 'icon-plus',
      run: () =>
        router.push({ path: '/service/list', query: { action: 'create' } }),
    },
    {
      key: 'action:theme',
      title: t('commandPalette.action.theme'),
      group: 'action',
      icon: isDark.value ? 'icon-sun-fill' : 'icon-moon-fill',
      run: toggleTheme,
    },
    {
      key: 'action:shortcuts',
      title: t('commandPalette.action.shortcuts'),
      group: 'action',
      icon: 'icon-settings',
      run: showShortcuts,
    },
  ]);

  /**
   * 实体搜索：关键字 >= 2 时并行拉取任务/服务/服务器前 5 条，作为可跳转项。
   * 任务项复用 deploy 页 taskId 深链（自动打开日志抽屉）。
   */
  const searchEntities = async (kw: string) => {
    if (kw.length < 2) {
      entityCommands.value = [];
      return;
    }
    try {
      const [taskRes, serviceRes, serverRes] = await Promise.all([
        pageTasks({ serviceName: kw, pageNum: 1, pageSize: 5 }),
        pageServices({ name: kw, pageNum: 1, pageSize: 5 }),
        pageServers({ name: kw, pageNum: 1, pageSize: 5 }),
      ]);
      const cmds: Command[] = [];
      (taskRes.data?.list || []).forEach((task) => {
        cmds.push({
          key: `entity:task:${task.id}`,
          title: `${task.serviceName} #${task.id}`,
          group: 'entity',
          icon: 'icon-history',
          hint: `${t('commandPalette.entity.task')} · ${task.status}`,
          run: () =>
            router.push({
              path: '/deploy/list',
              query: { taskId: String(task.id) },
            }),
        });
      });
      (serviceRes.data?.list || []).forEach((svc) => {
        cmds.push({
          key: `entity:service:${svc.id}`,
          title: svc.displayName || svc.name,
          group: 'entity',
          icon: 'icon-apps',
          hint: t('commandPalette.entity.service'),
          run: () =>
            router.push({ path: '/service/list', query: { name: svc.name } }),
        });
      });
      (serverRes.data?.list || []).forEach((srv) => {
        cmds.push({
          key: `entity:server:${srv.id}`,
          title: srv.name,
          group: 'entity',
          icon: 'icon-computer',
          hint: `${t('commandPalette.entity.server')} · ${srv.host}`,
          run: () =>
            router.push({ path: '/server/list', query: { name: srv.name } }),
        });
      });
      entityCommands.value = cmds;
    } catch {
      entityCommands.value = [];
    }
  };

  const allCommands = computed<Command[]>(() => [
    ...entityCommands.value,
    ...pageCommands.value,
    ...actionCommands.value,
  ]);

  const filtered = computed<Command[]>(() => {
    const kw = keyword.value.trim().toLowerCase();
    if (!kw) {
      return allCommands.value;
    }
    return allCommands.value.filter(
      (cmd) =>
        cmd.title.toLowerCase().includes(kw) ||
        (cmd.hint || '').toLowerCase().includes(kw)
    );
  });

  /** 分组标题文案 */
  const groupLabelOf = (group: string): string => {
    if (group === 'page') {
      return t('commandPalette.group.pages');
    }
    if (group === 'action') {
      return t('commandPalette.group.actions');
    }
    return t('commandPalette.group.entity');
  };

  /** 生成分组渲染行：组变化时插入标题行，item 保留在 filtered 中的扁平索引 */
  const rows = computed<Row[]>(() => {
    const res: Row[] = [];
    let lastGroup = '';
    filtered.value.forEach((cmd, index) => {
      if (cmd.group !== lastGroup) {
        res.push({
          type: 'header',
          key: `header-${cmd.group}-${index}`,
          label: groupLabelOf(cmd.group),
        });
        lastGroup = cmd.group;
      }
      res.push({ type: 'item', key: cmd.key, cmd, index });
    });
    return res;
  });

  const moveActive = (delta: number) => {
    const len = filtered.value.length;
    if (!len) {
      return;
    }
    activeIndex.value = (activeIndex.value + delta + len) % len;
  };

  const open = () => {
    visible.value = true;
  };

  const close = () => {
    visible.value = false;
  };

  const runCommand = (cmd?: Command) => {
    if (!cmd) {
      return;
    }
    close();
    if (cmd.run) {
      cmd.run();
      return;
    }
    if (cmd.name) {
      router.push({ name: cmd.name });
    }
  };

  const onKeydown = (e: KeyboardEvent) => {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      moveActive(1);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      moveActive(-1);
    } else if (e.key === 'Enter') {
      e.preventDefault();
      runCommand(filtered.value[activeIndex.value]);
    }
  };

  const onGlobalKey = (e: KeyboardEvent) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
      e.preventDefault();
      if (visible.value) {
        close();
      } else {
        open();
      }
    } else if (e.key === 'Escape' && visible.value) {
      close();
    }
  };

  watch(keyword, (kw) => {
    activeIndex.value = 0;
    if (searchTimer) {
      clearTimeout(searchTimer);
    }
    searchTimer = setTimeout(() => searchEntities(kw.trim()), 300);
  });

  watch(visible, (v) => {
    if (v) {
      keyword.value = '';
      activeIndex.value = 0;
      entityCommands.value = [];
      nextTick(() => inputRef.value?.focus());
    } else if (searchTimer) {
      clearTimeout(searchTimer);
    }
  });

  watch(activeIndex, (idx) => {
    nextTick(() => {
      const el = document.getElementById(`cmd-item-${idx}`);
      el?.scrollIntoView({ block: 'nearest' });
    });
  });

  onMounted(() => {
    window.addEventListener('keydown', onGlobalKey);
  });

  onUnmounted(() => {
    window.removeEventListener('keydown', onGlobalKey);
  });
</script>

<style scoped lang="less">
  .cmd-toggle {
    font-size: 17px;
  }

  .cmd-overlay {
    position: fixed;
    z-index: 1100;
    display: flex;
    align-items: flex-start;
    justify-content: center;
    padding-top: 12vh;
    background-color: rgb(0 0 0 / 45%);
    inset: 0;
  }

  .cmd-panel {
    width: 560px;
    max-width: 92vw;
    overflow: hidden;
    background-color: var(--color-bg-2);
    border-radius: 10px;
    box-shadow: 0 12px 48px rgb(0 0 0 / 25%);
  }

  .cmd-input {
    padding: 12px 14px;
    border-bottom: 1px solid var(--color-border-2);
  }

  .cmd-list {
    max-height: 360px;
    padding: 6px 0;
    overflow-y: auto;
  }

  .cmd-group-title {
    padding: 6px 16px;
    color: var(--color-text-3);
    font-size: 12px;
  }

  .cmd-item {
    display: flex;
    gap: 10px;
    align-items: center;
    padding: 8px 16px;
    cursor: pointer;

    .cmd-item-icon {
      display: inline-flex;
      align-items: center;
      color: var(--color-text-2);
      font-size: 16px;
    }

    .cmd-item-title {
      flex: 1;
      overflow: hidden;
      color: var(--color-text-1);
      font-size: 14px;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .cmd-item-hint {
      color: var(--color-text-3);
      font-size: 12px;
    }

    .cmd-item-arrow {
      color: transparent;
      font-size: 12px;
    }
  }

  .cmd-item-active {
    background-color: var(--color-fill-2);

    .cmd-item-arrow {
      color: var(--color-text-3);
    }
  }

  .cmd-empty {
    padding: 32px 0;
    color: var(--color-text-3);
    font-size: 13px;
    text-align: center;
  }

  .cmd-footer {
    padding: 8px 16px;
    color: var(--color-text-3);
    font-size: 12px;
    background-color: var(--color-fill-1);
    border-top: 1px solid var(--color-border-2);
  }
</style>
