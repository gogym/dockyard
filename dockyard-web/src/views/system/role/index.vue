<template>
  <div class="system-role">
    <a-card class="general-card" :title="t('systemRole.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-input
          v-model="query.code"
          :placeholder="t('systemRole.codePlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-input
          v-model="query.name"
          :placeholder="t('systemRole.namePlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-select
          v-model="query.status"
          :placeholder="t('systemRole.statusPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option :value="1">{{ t('systemRole.statusEnabled') }}</a-option>
          <a-option :value="0">{{ t('systemRole.statusDisabled') }}</a-option>
        </a-select>
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('systemRole.search') }}
        </a-button>
        <a-button @click="resetQuery">
          <template #icon><icon-refresh /></template>
          {{ t('systemRole.reset') }}
        </a-button>
        <a-button
          v-permission="['role:edit']"
          type="primary"
          status="success"
          @click="openCreate"
        >
          <template #icon><icon-plus /></template>
          {{ t('systemRole.create') }}
        </a-button>
      </div>

      <!-- 表格 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :scroll="{ x: 1100 }"
        row-key="id"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            :title="t('systemRole.colCode')"
            :width="160"
            align="center"
          >
            <template #cell="{ record }">
              <a-space>
                <span>{{ record.code }}</span>
                <a-tag
                  v-if="isBuiltIn(record.code)"
                  size="small"
                  color="orangered"
                >
                  {{ t('systemRole.builtInTag') }}
                </a-tag>
              </a-space>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('systemRole.colName')"
            data-index="name"
            :width="160"
            align="center"
          />
          <a-table-column
            :title="t('systemRole.colPermissions')"
            :width="220"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag v-if="hasAll(record)" color="red">{{
                t('systemRole.allPermissions')
              }}</a-tag>
              <span v-else>{{
                t('systemRole.permissionCount', {
                  count: record.permissions?.length || 0,
                })
              }}</span>
            </template>
          </a-table-column>
          <a-table-column
            :title="t('systemRole.colStatus')"
            :width="100"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('systemRole.statusEnabled')"
                :label-off="t('systemRole.statusDisabled')"
              />
            </template>
          </a-table-column>
          <a-table-column
            :title="t('systemRole.colRemark')"
            data-index="remark"
            ellipsis
            tooltip
            align="center"
          />
          <a-table-column
            :title="t('systemRole.colCreatedAt')"
            :width="180"
            align="center"
          >
            <template #cell="{ record }">{{
              formatDateTime(record.createdAt)
            }}</template>
          </a-table-column>
          <a-table-column
            :title="t('systemRole.colOperation')"
            :width="180"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <a-button
                v-if="has(['role:edit'])"
                size="mini"
                type="text"
                @click="openEdit(record)"
              >
                {{ t('systemRole.edit') }}
              </a-button>
              <a-popconfirm
                :content="t('systemRole.deleteConfirm')"
                @ok="onDelete(record)"
              >
                <a-button
                  v-if="has(['role:delete'])"
                  size="mini"
                  type="text"
                  status="danger"
                  :disabled="isBuiltIn(record.code)"
                >
                  {{ t('systemRole.delete') }}
                </a-button>
              </a-popconfirm>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('systemRole.emptyTitle')"
            :description="t('systemRole.emptyDesc')"
          >
            <a-button
              v-if="has(['role:edit'])"
              type="primary"
              size="small"
              @click="openCreate"
            >
              {{ t('systemRole.create') }}
            </a-button>
          </EmptyState>
        </template>
      </a-table>
    </a-card>

    <!-- 新增/编辑抽屉 -->
    <a-drawer
      v-model:visible="drawerVisible"
      :title="isEdit ? t('systemRole.editTitle') : t('systemRole.createTitle')"
      :width="560"
      unmount-on-close
    >
      <a-form ref="formRef" :model="form" layout="vertical">
        <a-form-item
          field="code"
          :label="t('systemRole.code')"
          :rules="[{ required: true, message: t('systemRole.codeRequired') }]"
          :help="t('systemRole.codeHint')"
        >
          <a-input
            v-model="form.code"
            :max-length="64"
            :disabled="isEdit && isBuiltIn(form.code)"
          />
        </a-form-item>
        <a-form-item
          field="name"
          :label="t('systemRole.name')"
          :rules="[{ required: true, message: t('systemRole.nameRequired') }]"
        >
          <a-input v-model="form.name" :max-length="64" />
        </a-form-item>
        <a-form-item field="status" :label="t('systemRole.status')">
          <a-switch
            v-model="form.statusEnabled"
            :checked-value="true"
            :unchecked-value="false"
          />
        </a-form-item>
        <a-form-item field="remark" :label="t('systemRole.remark')">
          <a-textarea
            v-model="form.remark"
            :max-length="255"
            :auto-size="{ minRows: 2, maxRows: 4 }"
          />
        </a-form-item>

        <a-divider style="margin: 4px 0 16px" />

        <a-form-item field="permissions" :label="t('systemRole.permissions')">
          <div class="perm-panel">
            <div class="perm-all">
              <a-checkbox v-model="allPermissions">
                {{ t('systemRole.allPermissions') }}
              </a-checkbox>
              <div class="perm-hint">{{
                t('systemRole.allPermissionsHint')
              }}</div>
            </div>
            <template v-if="!allPermissions">
              <div class="perm-toolbar">
                <a-button size="mini" type="text" @click="selectAll">{{
                  t('systemRole.selectAll')
                }}</a-button>
                <a-button size="mini" type="text" @click="clearAll">{{
                  t('systemRole.clearAll')
                }}</a-button>
              </div>
              <div
                v-for="grp in groupedCatalog"
                :key="grp.group"
                class="perm-group"
              >
                <div class="perm-group-title">{{ grp.group }}</div>
                <a-checkbox-group v-model="selectedPermissions">
                  <a-checkbox
                    v-for="item in grp.items"
                    :key="item.code"
                    :value="item.code"
                  >
                    {{ item.label }}
                    <span class="perm-code">{{ item.code }}</span>
                  </a-checkbox>
                </a-checkbox-group>
              </div>
            </template>
          </div>
        </a-form-item>
      </a-form>
      <template #footer>
        <a-space>
          <a-button @click="drawerVisible = false">{{
            t('systemRole.cancel')
          }}</a-button>
          <a-button type="primary" :loading="saving" @click="onSave">{{
            t('systemRole.save')
          }}</a-button>
        </a-space>
      </template>
    </a-drawer>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import { formatDateTime } from '@/utils';
  import useQueryPersist from '@/hooks/query-persist';
  import usePermission from '@/hooks/permission';
  import {
    pageRoles,
    saveRole,
    deleteRole,
    fetchPermissionCatalog,
    type RoleItem,
    type RoleSaveData,
    type PermissionCatalogItem,
  } from '@/api/role';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import type { Id } from '@/api/id';

  const { t } = useI18n();
  const { has } = usePermission();
  const ALL_PERMISSION = '*';
  const BUILT_IN_CODES = ['admin', 'operator', 'viewer'];

  const loading = ref(false);
  const saving = ref(false);
  const drawerVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  const tableData = ref<RoleItem[]>([]);
  const catalog = ref<PermissionCatalogItem[]>([]);
  const formRef = ref();

  const query = reactive({
    code: '',
    name: '',
    status: undefined as number | undefined,
    pageNum: 1,
    pageSize: 10,
  });
  const pagination = reactive({
    total: 0,
    current: 1,
    pageSize: 10,
    showTotal: true,
  });

  useQueryPersist('systemRole', query);

  const defaultForm = () => ({
    code: '',
    name: '',
    remark: '',
    statusEnabled: true,
  });
  const form = reactive(defaultForm());
  const allPermissions = ref(false);
  const selectedPermissions = ref<string[]>([]);

  const isBuiltIn = (code?: string) => !!code && BUILT_IN_CODES.includes(code);
  const hasAll = (record: RoleItem) =>
    (record.permissions || []).includes(ALL_PERMISSION);

  // 按 group 分组权限目录
  const groupedCatalog = computed(() => {
    const map = new Map<string, PermissionCatalogItem[]>();
    catalog.value.forEach((item) => {
      const list = map.get(item.group) || [];
      list.push(item);
      map.set(item.group, list);
    });
    return Array.from(map.entries()).map(([group, items]) => ({
      group,
      items,
    }));
  });

  const selectAll = () => {
    selectedPermissions.value = catalog.value.map((item) => item.code);
  };
  const clearAll = () => {
    selectedPermissions.value = [];
  };

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageRoles({ ...query });
      tableData.value = res.data?.list || [];
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const loadCatalog = async () => {
    try {
      const res = await fetchPermissionCatalog();
      catalog.value = res.data || [];
    } catch {
      // 请求层已统一提示
    }
  };

  const search = () => {
    query.pageNum = 1;
    loadData();
  };

  const resetQuery = () => {
    query.code = '';
    query.name = '';
    query.status = undefined;
    query.pageNum = 1;
    loadData();
  };

  const onPageChange = (page: number) => {
    query.pageNum = page;
    loadData();
  };

  /** 每页条数变更：arco 只发事件、不改 props，pageSize 必须由本组件接住，否则分页器这一项是死控件 */
  const onPageSizeChange = (size: number) => {
    query.pageSize = size;
    query.pageNum = 1;
    pagination.pageSize = size;
    pagination.current = 1;
    loadData();
  };

  const openCreate = () => {
    isEdit.value = false;
    editingId.value = null;
    Object.assign(form, defaultForm());
    allPermissions.value = false;
    selectedPermissions.value = [];
    drawerVisible.value = true;
  };

  const openEdit = (record: RoleItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    Object.assign(form, {
      code: record.code,
      name: record.name,
      remark: record.remark || '',
      statusEnabled: record.status === 1,
    });
    const perms = record.permissions || [];
    allPermissions.value = perms.includes(ALL_PERMISSION);
    selectedPermissions.value = allPermissions.value ? [] : [...perms];
    drawerVisible.value = true;
  };

  const onSave = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return;
    }
    const permissions = allPermissions.value
      ? [ALL_PERMISSION]
      : [...selectedPermissions.value];
    if (permissions.length === 0) {
      Message.warning(t('systemRole.permissionsRequired'));
      return;
    }
    saving.value = true;
    try {
      const data: RoleSaveData = {
        id: editingId.value || undefined,
        code: form.code,
        name: form.name,
        permissions,
        remark: form.remark,
        status: form.statusEnabled ? 1 : 0,
      };
      await saveRole(data);
      Message.success(t('systemRole.saveSuccess'));
      drawerVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  const onDelete = async (record: RoleItem) => {
    try {
      await deleteRole(record.id);
      Message.success(t('systemRole.deleteSuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  onMounted(() => {
    loadCatalog();
    loadData();
  });
</script>

<style scoped lang="less">
  .system-role {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }

  .perm-panel {
    width: 100%;

    .perm-all {
      margin-bottom: 8px;
    }

    .perm-hint {
      margin-top: 2px;
      color: var(--color-text-3);
      font-size: 12px;
    }

    .perm-toolbar {
      display: flex;
      gap: 8px;
      margin-bottom: 8px;
    }

    .perm-group {
      margin-bottom: 8px;
      padding: 8px 12px;
      background-color: var(--color-fill-1);
      border-radius: 4px;

      &-title {
        margin-bottom: 6px;
        color: var(--color-text-1);
        font-weight: 500;
      }

      :deep(.arco-checkbox) {
        width: 100%;
        margin-right: 0;
      }
    }

    .perm-code {
      margin-left: 6px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }
</style>
