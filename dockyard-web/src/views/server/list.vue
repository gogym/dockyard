<template>
  <div class="server-list">
    <a-card class="general-card" :title="t('serverList.title')">
      <!-- 搜索栏 -->
      <div class="filter-bar">
        <a-input
          v-model="query.name"
          :placeholder="t('serverList.namePlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-input
          v-model="query.host"
          :placeholder="t('serverList.hostPlaceholder')"
          allow-clear
          style="width: 200px"
          @clear="search"
          @press-enter="search"
        />
        <a-select
          v-model="query.status"
          :placeholder="t('serverList.statusPlaceholder')"
          allow-clear
          style="width: 140px"
          @change="search"
        >
          <a-option :value="1">{{ t('serverList.statusEnabled') }}</a-option>
          <a-option :value="0">{{ t('serverList.statusDisabled') }}</a-option>
        </a-select>
        <a-button type="primary" @click="search">
          <template #icon><icon-search /></template>
          {{ t('serverList.search') }}
        </a-button>
        <a-button
          v-permission="['server:edit']"
          type="primary"
          status="success"
          @click="openCreate"
        >
          <template #icon><icon-plus /></template>
          {{ t('serverList.create') }}
        </a-button>
        <a-button
          type="outline"
          data-tour="server-alert"
          @click="alertVisible = true"
        >
          <template #icon><icon-notification /></template>
          {{ t('serverList.alertEntry') }}
        </a-button>
        <TableColumnSetting
          :columns="columnMetas"
          :hidden="cols.hidden.value"
          :widths="cols.widths.value"
          :title="t('tableColumn.setting')"
          :button-text="t('tableColumn.button')"
          :reset-text="t('tableColumn.reset')"
          @toggle="cols.toggle"
          @reset="cols.reset"
          @set-width="cols.setWidth"
        />
      </div>

      <!-- 表格 -->
      <a-table
        :data="tableData"
        :loading="loading"
        :pagination="pagination"
        :size="tableSize"
        :scroll="{ x: 1750 }"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #columns>
          <a-table-column
            v-if="cols.isVisible('name')"
            :title="t('serverList.colName')"
            data-index="name"
            :width="cols.getWidth('name')"
            align="center"
          />
          <a-table-column
            v-if="cols.isVisible('machineType')"
            :title="t('serverList.colMachineType')"
            :width="cols.getWidth('machineType')"
            align="center"
          >
            <template #cell="{ record }">
              <!-- 本地=平台本机（免 SSH）；远程=SSH 接管的服务器 -->
              <a-tag v-if="record.isLocal" color="green">{{
                t('serverList.machineLocal')
              }}</a-tag>
              <a-tag v-else color="arcoblue">{{
                t('serverList.machineRemote')
              }}</a-tag>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('host')"
            :title="t('serverList.colHost')"
            :width="cols.getWidth('host')"
            align="center"
          >
            <template #cell="{ record }">
              <template v-if="record.isLocal">{{ record.host }}</template>
              <template v-else>{{ record.host }}:{{ record.sshPort }}</template>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('sshUser')"
            :title="t('serverList.colSshUser')"
            data-index="sshUser"
            :width="cols.getWidth('sshUser')"
            align="center"
          >
            <template #cell="{ record }"
              ><span v-if="record.isLocal">-</span
              ><template v-else>{{ record.sshUser }}</template></template
            >
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('authType')"
            :title="t('serverList.colAuthType')"
            :width="cols.getWidth('authType')"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag v-if="record.authType === 'password'" color="arcoblue">{{
                t('serverList.authPassword')
              }}</a-tag>
              <a-tag v-else color="purple">{{ t('serverList.authKey') }}</a-tag>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('role')"
            :title="t('serverList.colRole')"
            :width="cols.getWidth('role')"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag :color="roleColor(record.role)">{{
                roleLabel(record.role)
              }}</a-tag>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('env')"
            :title="t('serverList.colEnv')"
            :width="cols.getWidth('env')"
            align="center"
          >
            <template #cell="{ record }">
              <a-tag v-if="record.envName" size="small" color="cyan">{{
                record.envName
              }}</a-tag>
              <span v-else class="env-none">-</span>
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('credentialMasked')"
            :title="t('serverList.colCredential')"
            :width="cols.getWidth('credentialMasked')"
            align="center"
          >
            <template #cell="{ record }"
              ><span v-if="record.isLocal">-</span
              ><template v-else>{{
                record.credentialMasked
              }}</template></template
            >
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('status')"
            :title="t('serverList.colStatus')"
            :width="cols.getWidth('status')"
            align="center"
          >
            <template #cell="{ record }">
              <StatusTag
                kind="enabled"
                :value="record.status"
                :label-on="t('serverList.statusEnabled')"
                :label-off="t('serverList.statusDisabled')"
              />
            </template>
          </a-table-column>
          <a-table-column
            v-if="cols.isVisible('remark')"
            :title="t('serverList.colRemark')"
            data-index="remark"
            ellipsis
            tooltip
            align="center"
          />
          <a-table-column
            :title="t('serverList.colOperation')"
            :width="190"
            :fixed="'right'"
            align="center"
          >
            <template #cell="{ record }">
              <!-- 行内只保留高频的资源监控，低频操作收进「更多」下拉；nowrap 防止按钮文字折行 -->
              <a-button
                size="mini"
                type="text"
                class="op-btn"
                @click="openMonitor(record)"
                >{{ t('serverList.monitor') }}</a-button
              >
              <a-dropdown trigger="click" position="br">
                <a-button size="mini" type="text" class="op-btn">
                  <span>{{ t('serverList.more') }}</span>
                  <icon-more />
                </a-button>
                <template #content>
                  <!-- 平台本机：不经 SSH，SSH 连通性测试不适用；支持重新探测刷新本机地址与探测备注 -->
                  <a-doption
                    v-if="record.isLocal && has(['server:edit'])"
                    @click="openRediscover(record)"
                    >{{ t('serverList.rediscover') }}</a-doption
                  >
                  <a-doption
                    v-else-if="has(['server:edit'])"
                    :disabled="testingId === record.id"
                    @click="onTestSsh(record)"
                  >
                    {{ t('serverList.test') }}
                  </a-doption>
                  <a-doption
                    v-if="has(['server:edit'])"
                    @click="openEnvCheck(record)"
                    >{{ t('serverList.envCheck') }}</a-doption
                  >
                  <a-doption
                    v-if="has(['deploy:cleanup'])"
                    @click="openDiskCleanup(record)"
                    >{{ t('serverList.diskCleanup') }}</a-doption
                  >
                  <a-doption
                    v-if="has(['server:edit'])"
                    @click="openEdit(record)"
                    >{{ t('serverList.edit') }}</a-doption
                  >
                  <a-doption
                    v-if="has(['server:delete'])"
                    class="danger-option"
                    @click="onConfirmDelete(record)"
                    >{{ t('serverList.delete') }}</a-doption
                  >
                </template>
              </a-dropdown>
            </template>
          </a-table-column>
        </template>
        <template #empty>
          <EmptyState
            :title="t('serverList.emptyTitle')"
            :description="t('serverList.emptyDesc')"
          >
            <a-button
              v-if="has(['server:edit'])"
              type="primary"
              size="small"
              @click="openCreate"
              >{{ t('serverList.create') }}</a-button
            >
          </EmptyState>
        </template>
      </a-table>
    </a-card>

    <!-- 新增/编辑抽屉 -->
    <a-drawer
      v-model:visible="drawerVisible"
      :title="isEdit ? t('serverList.editTitle') : t('serverList.createTitle')"
      :width="480"
      unmount-on-close
    >
      <a-form ref="formRef" :model="form" layout="vertical">
        <a-form-item v-if="!isEdit" :label="t('serverList.serverType')">
          <a-radio-group
            v-model="createType"
            type="button"
            @change="onTypeChange"
          >
            <a-radio value="remote">{{ t('serverList.remoteType') }}</a-radio>
            <a-radio value="local">{{ t('serverList.localType') }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-alert v-if="editingLocal" type="info" class="local-edit-alert">{{
          t('serverList.localEditHint')
        }}</a-alert>
        <a-alert
          v-if="isLocalCreate && localDetect?.exists"
          type="warning"
          class="local-edit-alert"
        >
          {{ t('serverList.localExistsWarn') }}
        </a-alert>
        <!-- 容器化部署时「本机」=容器环境：宿主机路径不可直接探测，引导挂载或 SSH 纳管 -->
        <a-alert
          v-if="(isLocalCreate || editingLocal) && localDetect?.inContainer"
          type="warning"
          class="local-edit-alert"
        >
          {{ t('serverList.localContainerHint') }}
        </a-alert>
        <a-form-item
          field="name"
          :label="t('serverList.colName')"
          :rules="[{ required: true, message: t('serverList.nameRequired') }]"
        >
          <a-input v-model="form.name" :max-length="64" />
        </a-form-item>
        <a-form-item
          v-if="!editingLocal"
          field="host"
          :label="t('serverList.colHost')"
          :rules="[{ required: true, message: t('serverList.hostRequired') }]"
          :help="isLocalCreate ? localDetectHint : undefined"
        >
          <!-- 本机类型：从探测候选（内网 IP + 127.0.0.1）中选取，也允许手输 -->
          <a-select
            v-if="isLocalCreate"
            v-model="form.host"
            allow-create
            :loading="detecting"
          >
            <a-option v-for="ip in localHostOptions" :key="ip" :value="ip">{{
              ip
            }}</a-option>
          </a-select>
          <a-input
            v-else
            v-model="form.host"
            :max-length="128"
            placeholder="192.168.1.100"
          />
        </a-form-item>
        <a-form-item
          v-if="!editingLocal && !isLocalCreate"
          field="sshPort"
          :label="t('serverList.sshPort')"
          :rules="[
            { required: true, message: t('serverList.sshPortRequired') },
          ]"
        >
          <a-input-number
            v-model="form.sshPort"
            :min="1"
            :max="65535"
            style="width: 100%"
          />
        </a-form-item>
        <a-form-item
          v-if="!editingLocal && !isLocalCreate"
          field="sshUser"
          :label="t('serverList.colSshUser')"
          :rules="[
            { required: true, message: t('serverList.sshUserRequired') },
          ]"
        >
          <a-input v-model="form.sshUser" :max-length="64" placeholder="root" />
        </a-form-item>
        <a-form-item
          v-if="!editingLocal && !isLocalCreate"
          field="authType"
          :label="t('serverList.colAuthType')"
        >
          <a-radio-group v-model="form.authType">
            <a-radio value="password">{{
              t('serverList.authPassword')
            }}</a-radio>
            <a-radio value="private_key">{{ t('serverList.authKey') }}</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item
          field="role"
          :label="t('serverList.role')"
          :help="
            editingLocal || isLocalCreate
              ? t('serverList.localRoleHint')
              : t('serverList.roleHint')
          "
        >
          <a-select v-model="form.role">
            <a-option value="target">{{ t('serverList.roleTarget') }}</a-option>
            <a-option value="builder">{{
              t('serverList.roleBuilder')
            }}</a-option>
            <a-option value="both">{{ t('serverList.roleBoth') }}</a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          field="gitProxy"
          :label="t('serverList.proxy')"
          :help="t('serverList.proxyHint')"
          :rules="[
            {
              // 规则单一来源于 ./proxy-rule.ts，与后端 CommandValidator.PROXY_URL_REGEX 对齐
              match: PROXY_URL_PATTERN,
              message: t('serverList.proxyHint'),
            },
          ]"
        >
          <a-input
            v-model="form.gitProxy"
            :max-length="255"
            allow-clear
            :placeholder="t('serverList.proxyPlaceholder')"
          />
        </a-form-item>
        <a-form-item
          field="envId"
          :label="t('serverList.env')"
          :help="t('serverList.envHint')"
        >
          <a-select
            v-model="form.envId"
            allow-clear
            :placeholder="t('serverList.envNone')"
          >
            <a-option v-for="env in envOptions" :key="env.id" :value="env.id">
              {{ env.name }}（{{ env.code }}）
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          v-if="!editingLocal && !isLocalCreate"
          field="credential"
          :label="t('serverList.credential')"
          :rules="credentialRules"
          :help="isEdit ? t('serverList.credentialEditHint') : undefined"
        >
          <a-input
            v-if="form.authType === 'password'"
            v-model="form.credential"
            :max-length="128"
            placeholder="******"
          />
          <a-textarea
            v-else
            v-model="form.credential"
            :auto-size="{ minRows: 2, maxRows: 8 }"
            placeholder="-----BEGIN OPENSSH PRIVATE KEY-----"
          />
        </a-form-item>
        <a-form-item field="status" :label="t('serverList.colStatus')">
          <a-switch
            v-model="form.statusEnabled"
            :checked-value="true"
            :unchecked-value="false"
          />
        </a-form-item>
        <a-form-item field="remark" :label="t('serverList.colRemark')">
          <a-textarea
            v-model="form.remark"
            :max-length="255"
            :auto-size="{ minRows: 2, maxRows: 4 }"
          />
        </a-form-item>
      </a-form>
      <template #footer>
        <a-space>
          <a-button
            v-if="!editingLocal && !isLocalCreate"
            :loading="testingForm"
            @click="onTestConnection"
          >
            <template #icon><icon-link /></template>
            {{ t('serverList.testConnection') }}
          </a-button>
          <a-button @click="drawerVisible = false">{{
            t('serverList.cancel')
          }}</a-button>
          <a-button
            type="primary"
            :loading="saving"
            :disabled="isLocalCreate && !!localDetect?.exists"
            @click="onSave"
          >
            {{ t('serverList.save') }}
          </a-button>
        </a-space>
      </template>
    </a-drawer>

    <!-- 资源监控抽屉 -->
    <ServerMonitor
      v-model:visible="monitorVisible"
      :server-id="monitorServerId"
      :server-name="monitorServerName"
    />

    <!-- 监控阈值告警管理 -->
    <AlertModal v-model:visible="alertVisible" :servers="tableData" />

    <!-- 构建环境检测：检测该机构建工具可用性（本机免 SSH，远程经 SSH） -->
    <a-modal
      v-model:visible="envCheckVisible"
      :title="t('serverList.envCheckTitle')"
      :width="520"
      :footer="false"
      unmount-on-close
    >
      <a-spin :loading="envCheckLoading" style="width: 100%">
        <div class="env-check-list">
          <div
            v-for="item in envCheckItems"
            :key="item.key"
            class="env-check-item"
          >
            <span class="env-check-name">{{ item.label }}</span>
            <a-tag v-if="item.installed" color="green">{{
              t('serverList.envInstalled')
            }}</a-tag>
            <a-tag v-else color="red">{{ t('serverList.envMissing') }}</a-tag>
            <span class="env-check-version" :title="item.version || ''">{{
              item.version || '-'
            }}</span>
          </div>
        </div>
      </a-spin>
      <div class="env-check-footer">
        <a-button
          size="small"
          type="outline"
          :loading="envCheckLoading"
          @click="runEnvCheck"
        >
          <template #icon><icon-refresh /></template>
          {{ t('serverList.envRefresh') }}
        </a-button>
      </div>
    </a-modal>

    <!-- 构建磁盘清理：打开自动扫描（只读 dryRun）列出可回收镜像供勾选，
         执行中禁止关闭（掩码/ESC/右上角），确保能看到最终结果 -->
    <a-modal
      v-model:visible="cleanupVisible"
      :title="t('serverList.diskCleanupTitle')"
      :width="880"
      :mask-closable="!cleanupLoading"
      :esc-to-close="!cleanupLoading"
      :closable="!cleanupLoading"
      unmount-on-close
    >
      <a-alert type="warning" :style="{ marginBottom: '12px' }">{{
        t('serverList.diskCleanupAlert')
      }}</a-alert>
      <a-alert
        v-if="cleanupTarget"
        type="info"
        :style="{ marginBottom: '12px' }"
      >
        <div>{{ cleanupTarget.name }} · {{ cleanupTarget.host }}</div>
        <div v-if="cleanupHead" class="disk-head">{{ cleanupHead }}</div>
      </a-alert>
      <a-alert
        v-if="cleanupError"
        type="error"
        :style="{ marginBottom: '12px' }"
      >
        {{ cleanupError }}
      </a-alert>
      <a-alert
        v-if="cleanupResultShown"
        :type="cleanupFailed.length ? 'warning' : 'success'"
        :style="{ marginBottom: '12px' }"
      >
        <div>
          {{
            cleanupFailed.length
              ? t('serverList.diskResultPartial', {
                  removed: cleanupRemoved,
                  failed: cleanupFailed.length,
                })
              : t('serverList.diskResultRemoved', { removed: cleanupRemoved })
          }}
        </div>
        <ul v-if="cleanupFailed.length" class="disk-fail-list">
          <li v-for="item in cleanupFailed" :key="item.id">
            {{ item.id }}：{{ item.reason }}
          </li>
        </ul>
        <pre v-if="cleanupPruneOutput" class="compose-ps">{{
          cleanupPruneOutput
        }}</pre>
      </a-alert>
      <a-collapse
        v-if="cleanupSummary"
        :default-active-key="[]"
        :style="{ marginBottom: '12px' }"
      >
        <a-collapse-item key="summary" :header="t('serverList.diskSummaryLabel')">
          <pre class="compose-ps">{{ cleanupSummary }}</pre>
        </a-collapse-item>
      </a-collapse>
      <a-spin :loading="cleanupLoading" :tip="cleanupTip" style="width: 100%">
        <div class="disk-toolbar">
          <a-checkbox
            :model-value="allChecked"
            :indeterminate="someChecked && !allChecked"
            :disabled="deletableKeys.length === 0"
            @change="toggleAll"
          >
            {{ t('serverList.diskSelectAll') }}
          </a-checkbox>
          <a-checkbox v-model="cleanCache">{{
            t('serverList.diskCleanCache')
          }}</a-checkbox>
          <span class="disk-selected">{{
            t('serverList.diskSelectedCount', {
              n: selectedKeys.length,
            })
          }}</span>
          <a-button
            size="mini"
            type="text"
            :loading="cleanupLoading"
            @click="runDiskPreview"
          >
            <template #icon><icon-refresh /></template>
            {{ t('serverList.diskRescan') }}
          </a-button>
        </div>
        <a-table
          :data="cleanupImageList"
          row-key="id"
          size="small"
          :pagination="false"
          :scroll="{ y: 320 }"
        >
          <template #columns>
            <a-table-column :width="44" align="center">
              <template #cell="{ record }">
                <a-checkbox
                  :model-value="selectedKeys.includes(record.id)"
                  :disabled="record.inUse"
                  @change="
                    (v: boolean | (string | number | boolean)[]) =>
                      toggleOne(record.id, !!v)
                  "
                />
              </template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.diskColName')"
              :data-index="'reference'"
              ellipsis
              tooltip
            >
              <template #cell="{ record }">
                <span :class="{ 'img-none': record.dangling }">{{
                  record.reference
                }}</span>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('serverList.diskColId')"
              :data-index="'id'"
              :width="130"
              ellipsis
              tooltip
            />
            <a-table-column
              :title="t('serverList.diskColSize')"
              :data-index="'size'"
              :width="90"
            />
            <a-table-column
              :title="t('serverList.diskColCreated')"
              :data-index="'created'"
              :width="130"
            />
            <a-table-column
              :title="t('serverList.diskColStatus')"
              :width="90"
              align="center"
            >
              <template #cell="{ record }">
                <a-tag v-if="record.inUse" color="orange">{{
                  t('serverList.diskStatusInUse')
                }}</a-tag>
                <a-tag v-else-if="record.dangling" color="gray">{{
                  t('serverList.diskStatusDangling')
                }}</a-tag>
                <a-tag v-else color="green">{{
                  t('serverList.diskStatusDeletable')
                }}</a-tag>
              </template>
            </a-table-column>
          </template>
          <template #empty>{{ t('serverList.diskNoImages') }}</template>
        </a-table>
      </a-spin>
      <template #footer>
        <a-space>
          <a-button :disabled="cleanupLoading" @click="cleanupVisible = false">{{
            t('serverList.cancel')
          }}</a-button>
          <a-button
            status="danger"
            :loading="cleanupLoading"
            :disabled="cleanupLoading"
            @click="runCleanup('prune')"
          >
            {{ t('serverList.diskPruneAll') }}
          </a-button>
          <a-button
            type="primary"
            status="warning"
            :loading="cleanupLoading"
            :disabled="cleanupLoading"
            @click="runCleanup('selected')"
          >
            {{ t('serverList.diskRunSelected', { n: selectedKeys.length }) }}
          </a-button>
        </a-space>
      </template>
    </a-modal>

    <!-- 平台本机重新探测：环境变更后刷新本机地址与探测备注 -->
    <a-modal
      v-model:visible="rediscoverVisible"
      :title="t('serverList.rediscoverTitle')"
      :width="480"
      :mask-closable="false"
      unmount-on-close
      @before-ok="onRediscoverSubmit"
    >
      <a-alert type="info" :style="{ marginBottom: '16px' }">{{
        t('serverList.rediscoverHint')
      }}</a-alert>
      <a-alert
        v-if="rediscoverDetect?.inContainer"
        type="warning"
        :style="{ marginBottom: '16px' }"
      >
        {{ t('serverList.localContainerHint') }}
      </a-alert>
      <a-form :model="rediscoverForm" layout="vertical">
        <a-form-item :label="t('serverList.detectInfo')">
          <a-spin v-if="rediscoverDetecting" style="width: 100%" />
          <template v-else>
            <a-typography-text v-if="rediscoverDetect">
              {{
                t('serverList.localDetectHint', {
                  hostname: rediscoverDetect.hostname,
                  os: rediscoverDetect.os,
                })
              }}
            </a-typography-text>
            <span v-else class="env-none">{{
              t('serverList.localDetectFallback')
            }}</span>
          </template>
        </a-form-item>
        <a-form-item
          field="host"
          :label="t('serverList.colHost')"
          :rules="[{ required: true, message: t('serverList.hostRequired') }]"
        >
          <a-select
            v-model="rediscoverForm.host"
            allow-create
            :loading="rediscoverDetecting"
          >
            <a-option
              v-for="ip in rediscoverHostOptions"
              :key="ip"
              :value="ip"
              >{{ ip }}</a-option
            >
          </a-select>
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { useRoute } from 'vue-router';
  import useQueryPersist from '@/hooks/query-persist';
  import usePermission from '@/hooks/permission';
  import { Message } from '@arco-design/web-vue';
  import {
    pageServers,
    saveServer,
    saveLocalServer,
    detectLocal,
    rediscoverLocal,
    deleteServer,
    checkServerDelete,
    testSsh,
    testSshByParams,
    checkHostEnv,
    type ServerItem,
    type ServerSaveData,
    type LocalDetectInfo,
    type HostEnvItem,
  } from '@/api/server';
  import { listEnvs, type EnvInfo } from '@/api/env';
  import { scanDisk, cleanupImages, type DiskImage } from '@/api/deploy';
  import type { Id } from '@/api/id';
  import StatusTag from '@/components/status-tag/index.vue';
  import EmptyState from '@/components/empty-state/index.vue';
  import TableColumnSetting from '@/components/table-column-setting/index.vue';
  import ServerMonitor from '@/components/server-monitor/index.vue';
  import { confirmByInput } from '@/utils/confirm-input';
  import useTableColumns, { type ColumnMeta } from '@/hooks/table-columns';
  import useTableDensity from '@/hooks/table-density';
  import AlertModal from './alert-modal.vue';
  import { PROXY_URL_PATTERN } from './proxy-rule';

  const { t } = useI18n();
  const { has } = usePermission();
  const route = useRoute();
  const loading = ref(false);
  const saving = ref(false);
  const drawerVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  // 编辑对象是否为平台本机内置记录（仅开放名称/用途/备注/状态，SSH 连接信息不可改）
  const editingLocal = ref(false);
  // 新增抽屉类型：远程服务器 / 平台本机（本机类型自动探测主机信息，host 由候选中选取）
  const createType = ref<'remote' | 'local'>('remote');
  const localDetect = ref<LocalDetectInfo | null>(null);
  const detecting = ref(false);
  const isLocalCreate = computed(
    () => !isEdit.value && createType.value === 'local'
  );
  const localHostOptions = computed(() =>
    Array.from(new Set(['127.0.0.1', ...(localDetect.value?.ips || [])]))
  );
  const localDetectHint = computed(() => {
    if (!localDetect.value) {
      return t('serverList.localDetectFallback');
    }
    return t('serverList.localDetectHint', {
      hostname: localDetect.value.hostname,
      os: localDetect.value.os,
    });
  });
  const testingId = ref<Id | null>(null);
  const testingForm = ref(false);
  const tableData = ref<ServerItem[]>([]);
  const formRef = ref();
  // 环境候选（系统管理-环境管理维护）
  const envOptions = ref<EnvInfo[]>([]);
  const loadEnvs = async () => {
    try {
      const { data } = await listEnvs();
      envOptions.value = data || [];
    } catch {
      Message.warning(t('serverList.envLoadFailed'));
    }
  };

  // 资源监控抽屉
  const monitorVisible = ref(false);
  const monitorServerId = ref<Id | null>(null);
  const monitorServerName = ref('');

  // 监控阈值告警管理
  const alertVisible = ref(false);

  const openMonitor = (record: ServerItem) => {
    monitorServerId.value = record.id;
    monitorServerName.value = record.name;
    monitorVisible.value = true;
  };

  // ---------- 构建环境检测（检测该机构建工具：Docker/Compose/Git/Shell） ----------
  const envCheckVisible = ref(false);
  const envCheckLoading = ref(false);
  const envCheckServerId = ref<Id | null>(null);
  const envCheckResult = ref<Record<string, HostEnvItem>>({});

  /** 检测项展示顺序与标签，合并检测结果 */
  const envCheckItems = computed(() =>
    [
      { key: 'docker', label: t('serverList.envDocker') },
      { key: 'dockerCompose', label: t('serverList.envDockerCompose') },
      { key: 'git', label: t('serverList.envGit') },
      { key: 'shell', label: t('serverList.envShell') },
    ].map((item) => ({
      ...item,
      ...(envCheckResult.value[item.key] || {
        installed: false,
        version: null,
      }),
    }))
  );

  const runEnvCheck = async () => {
    envCheckLoading.value = true;
    try {
      const res = await checkHostEnv(envCheckServerId.value);
      envCheckResult.value = res.data || {};
    } catch {
      // 请求层已统一提示
    } finally {
      envCheckLoading.value = false;
    }
  };

  const openEnvCheck = (record: ServerItem) => {
    envCheckServerId.value = record.id;
    envCheckResult.value = {};
    envCheckVisible.value = true;
    runEnvCheck();
  };

  // ---------- 构建磁盘清理（扫描后可勾选镜像逐个删除） ----------
  const cleanupVisible = ref(false);
  const cleanupLoading = ref(false);
  const cleanupError = ref('');
  const cleanupTarget = ref<ServerItem | null>(null);
  // 扫描结果：head 执行环境说明、summary docker system df 汇总、imageList 可回收镜像清单
  const cleanupHead = ref('');
  const cleanupSummary = ref('');
  const cleanupImageList = ref<DiskImage[]>([]);
  // 勾选的待删镜像 ID（按 id 存储，同一镜像多 tag 不重复）
  const selectedKeys = ref<string[]>([]);
  const cleanCache = ref(false);
  // 上一次清理结果（重新扫描后仍展示本次摘要）
  const cleanupResultShown = ref(false);
  const cleanupRemoved = ref(0);
  const cleanupFailed = ref<{ id: string; reason: string }[]>([]);
  const cleanupPruneOutput = ref('');
  // 执行阶段：preview 扫描 / cleanup 清理，用于区分进行中文案
  const cleanupPhase = ref<'preview' | 'cleanup' | ''>('');
  // 已耗时秒数：清理可能持续数分钟，用计时器给出“仍在执行”的反馈
  const cleanupElapsed = ref(0);
  let cleanupTimer: ReturnType<typeof setInterval> | null = null;
  // 单次请求超时：扫描放宽到 60s，实际清理（远程 SSH + docker rmi/prune）放宽到 10min，
  // 避免默认 30s 中断前端请求而后台仍在执行，导致看不到最终结果
  const DISK_PREVIEW_TIMEOUT = 60000;
  const DISK_CLEANUP_TIMEOUT = 600000;

  const startCleanupTimer = () => {
    cleanupElapsed.value = 0;
    if (cleanupTimer) {
      clearInterval(cleanupTimer);
    }
    cleanupTimer = setInterval(() => {
      cleanupElapsed.value += 1;
    }, 1000);
  };
  const stopCleanupTimer = () => {
    if (cleanupTimer) {
      clearInterval(cleanupTimer);
      cleanupTimer = null;
    }
  };
  const cleanupTip = computed(() => {
    if (!cleanupLoading.value) {
      return '';
    }
    const label =
      cleanupPhase.value === 'cleanup'
        ? t('serverList.diskCleaningRunning')
        : t('serverList.diskScanning');
    return `${label} · ${t('serverList.diskCleanupElapsed', {
      sec: cleanupElapsed.value,
    })}`;
  });

  // 未被容器占用、可勾选删除的镜像 ID
  const deletableKeys = computed(() =>
    cleanupImageList.value.filter((item) => !item.inUse).map((item) => item.id)
  );
  const allChecked = computed(
    () =>
      deletableKeys.value.length > 0 &&
      deletableKeys.value.every((key) => selectedKeys.value.includes(key))
  );
  const someChecked = computed(() =>
    deletableKeys.value.some((key) => selectedKeys.value.includes(key))
  );

  const toggleOne = (id: string, checked: boolean) => {
    if (checked) {
      if (!selectedKeys.value.includes(id)) {
        selectedKeys.value = [...selectedKeys.value, id];
      }
    } else {
      selectedKeys.value = selectedKeys.value.filter((key) => key !== id);
    }
  };
  const toggleAll = () => {
    if (allChecked.value) {
      const remove = new Set(deletableKeys.value);
      selectedKeys.value = selectedKeys.value.filter((key) => !remove.has(key));
    } else {
      const add = new Set(selectedKeys.value);
      deletableKeys.value.forEach((key) => add.add(key));
      selectedKeys.value = Array.from(add);
    }
  };

  // 打开弹窗先做一次只读扫描（dryRun，不删除），返回可回收镜像清单供勾选；
  // 实际删除由「删除所选」/「一键清理未使用」+ 输入名称确认触发，不可逆
  const runDiskPreview = async () => {
    const record = cleanupTarget.value;
    if (!record || cleanupLoading.value) {
      return;
    }
    cleanupLoading.value = true;
    cleanupPhase.value = 'preview';
    startCleanupTimer();
    cleanupError.value = '';
    cleanupResultShown.value = false;
    try {
      const res = await scanDisk(record.id, { timeout: DISK_PREVIEW_TIMEOUT });
      const data = res.data;
      cleanupHead.value = data?.head || '';
      cleanupSummary.value = data?.summary || '';
      cleanupImageList.value = data?.images || [];
      selectedKeys.value = [];
      if (data?.error) {
        cleanupError.value = data.error;
      }
    } catch (err) {
      cleanupError.value =
        (err as Error)?.message || t('serverList.diskScanFailed');
    } finally {
      stopCleanupTimer();
      cleanupPhase.value = '';
      cleanupLoading.value = false;
    }
  };

  const openDiskCleanup = (record: ServerItem) => {
    cleanupTarget.value = record;
    cleanupHead.value = '';
    cleanupSummary.value = '';
    cleanupImageList.value = [];
    selectedKeys.value = [];
    cleanCache.value = false;
    cleanupResultShown.value = false;
    cleanupRemoved.value = 0;
    cleanupFailed.value = [];
    cleanupPruneOutput.value = '';
    cleanupError.value = '';
    cleanupVisible.value = true;
    runDiskPreview();
  };

  // mode='selected' 仅删勾选镜像；mode='prune' 一键清理全部未使用镜像
  const runCleanup = async (mode: 'selected' | 'prune') => {
    const record = cleanupTarget.value;
    if (!record || cleanupLoading.value) {
      return;
    }
    const imageIds = mode === 'selected' ? [...selectedKeys.value] : [];
    if (mode === 'selected' && imageIds.length === 0 && !cleanCache.value) {
      Message.warning(t('serverList.diskNoneSelected'));
      return;
    }
    const ok = await confirmByInput({
      title: t('serverList.diskCleanupConfirmTitle'),
      content: t('serverList.diskCleanupConfirmContent', { name: record.name }),
      keyword: record.name,
    });
    if (!ok) {
      return;
    }
    cleanupLoading.value = true;
    cleanupPhase.value = 'cleanup';
    startCleanupTimer();
    cleanupError.value = '';
    try {
      const res = await cleanupImages(
        {
          serverId: record.id,
          imageIds,
          cleanCache: cleanCache.value,
          pruneUnused: mode === 'prune',
        },
        { timeout: DISK_CLEANUP_TIMEOUT }
      );
      const data = res.data;
      const removed = data?.removed || 0;
      const failed = data?.failed || [];
      const pruneOutput = data?.output || '';
      if (failed.length > 0) {
        Message.warning(
          t('serverList.diskResultPartial', {
            removed,
            failed: failed.length,
          })
        );
      } else {
        Message.success(t('serverList.diskResultRemoved', { removed }));
      }
      // 清理后重新扫描刷新清单（scanDisk 会重置结果展示），随后回填本次结果摘要
      await runDiskPreview();
      cleanupRemoved.value = removed;
      cleanupFailed.value = failed;
      cleanupPruneOutput.value = pruneOutput;
      cleanupResultShown.value = true;
    } catch (err) {
      cleanupError.value =
        (err as Error)?.message || t('serverList.diskCleanupFailed');
      Message.error(t('serverList.diskCleanupFailed'));
    } finally {
      stopCleanupTimer();
      cleanupPhase.value = '';
      cleanupLoading.value = false;
    }
  };

  const query = reactive({
    name: '',
    host: '',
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

  // 筛选条件持久化
  useQueryPersist('server', query);

  // 列显隐与列宽配置；全局表格密度
  const columnMetas = computed<ColumnMeta[]>(() => [
    { key: 'name', title: t('serverList.colName'), width: 200 },
    { key: 'machineType', title: t('serverList.colMachineType'), width: 112 },
    { key: 'host', title: t('serverList.colHost'), width: 200 },
    { key: 'sshUser', title: t('serverList.colSshUser'), width: 200 },
    { key: 'authType', title: t('serverList.colAuthType'), width: 110 },
    { key: 'role', title: t('serverList.colRole'), width: 110 },
    { key: 'env', title: t('serverList.colEnv'), width: 120 },
    {
      key: 'credentialMasked',
      title: t('serverList.colCredential'),
      width: 200,
    },
    { key: 'status', title: t('serverList.colStatus'), width: 110 },
    { key: 'remark', title: t('serverList.colRemark') },
  ]);
  const cols = useTableColumns('server.columns', columnMetas.value);
  const { size: tableSize } = useTableDensity();

  const defaultForm = () => ({
    name: '',
    host: '',
    sshPort: 22,
    sshUser: 'root',
    authType: 'password',
    role: 'target',
    credential: '',
    remark: '',
    statusEnabled: true,
    gitProxy: '',
    envId: undefined as Id | undefined,
  });
  const form = reactive(defaultForm());

  // 切到本机类型时预填默认名称并探测主机信息（候选 IP/主机名/OS/是否已存在）
  const onTypeChange = async (value: string | number | boolean) => {
    if (value !== 'local') {
      return;
    }
    if (!form.name) {
      form.name = t('serverList.localDefaultName');
    }
    detecting.value = true;
    try {
      const res = await detectLocal();
      localDetect.value = res.data || null;
    } catch {
      localDetect.value = null;
    } finally {
      detecting.value = false;
    }
  };

  // 用途展示（存量数据 role 为空按仅部署处理）
  const roleLabel = (role?: string) => {
    if (role === 'builder') {
      return t('serverList.roleBuilder');
    }
    if (role === 'both') {
      return t('serverList.roleBoth');
    }
    return t('serverList.roleTarget');
  };
  const roleColor = (role?: string) => {
    if (role === 'builder') {
      return 'orange';
    }
    if (role === 'both') {
      return 'green';
    }
    return 'arcoblue';
  };

  // 编辑时凭据可不填（表示不修改）
  const credentialRules = computed(() =>
    isEdit.value
      ? []
      : [{ required: true, message: t('serverList.credentialRequired') }]
  );

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageServers({ ...query });
      tableData.value = res.data?.list || [];
      pagination.total = res.data?.total || 0;
      pagination.current = res.data?.pageNum || 1;
    } catch {
      // 请求层已统一提示
    } finally {
      loading.value = false;
    }
  };

  const search = () => {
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
    editingLocal.value = false;
    createType.value = 'remote';
    localDetect.value = null;
    Object.assign(form, defaultForm());
    drawerVisible.value = true;
  };

  const openEdit = (record: ServerItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    editingLocal.value = record.isLocal === 1;
    if (editingLocal.value) {
      // 编辑本机记录时也探测一次：容器内运行时展示「本机=容器环境」警告
      detectLocal()
        .then((res) => {
          localDetect.value = res.data || null;
        })
        .catch(() => {
          localDetect.value = null;
        });
    }
    Object.assign(form, {
      name: record.name,
      host: record.host,
      sshPort: record.sshPort,
      sshUser: record.sshUser,
      authType: record.authType,
      role: record.role || 'target',
      credential: '',
      remark: record.remark,
      statusEnabled: record.status === 1,
      gitProxy: record.gitProxy ?? '',
      envId: record.envId ?? undefined,
    });
    drawerVisible.value = true;
  };

  const onSave = async () => {
    const errors = await formRef.value?.validate();
    if (errors) {
      return;
    }
    saving.value = true;
    try {
      if (isLocalCreate.value) {
        // 平台本机：SSH 连接信息/凭据由后端内置占位，仅提交探测 host、环境归属与基础信息
        await saveLocalServer({
          name: form.name,
          host: form.host,
          role: form.role,
          remark: form.remark,
          status: form.statusEnabled ? 1 : 0,
          gitProxy: form.gitProxy.trim() || null,
          envId: form.envId ?? null,
        });
      } else {
        const data: ServerSaveData = {
          id: editingId.value || undefined,
          name: form.name,
          host: form.host,
          sshPort: form.sshPort,
          sshUser: form.sshUser,
          authType: form.authType,
          role: form.role,
          credential: form.credential,
          remark: form.remark,
          status: form.statusEnabled ? 1 : 0,
          gitProxy: form.gitProxy.trim() || null,
          envId: form.envId ?? null,
        };
        await saveServer(data);
      }
      Message.success(t('serverList.saveSuccess'));
      drawerVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  // ---------- 平台本机重新探测（环境变更后刷新 host 与探测备注） ----------
  const rediscoverVisible = ref(false);
  const rediscoverRecord = ref<ServerItem | null>(null);
  const rediscoverDetect = ref<LocalDetectInfo | null>(null);
  const rediscoverDetecting = ref(false);
  const rediscoverForm = reactive({ host: '' });
  const rediscoverHostOptions = computed(() =>
    Array.from(new Set(['127.0.0.1', ...(rediscoverDetect.value?.ips || [])]))
  );

  const openRediscover = async (record: ServerItem) => {
    rediscoverRecord.value = record;
    rediscoverForm.host = record.host;
    rediscoverDetect.value = null;
    rediscoverVisible.value = true;
    rediscoverDetecting.value = true;
    try {
      const res = await detectLocal();
      rediscoverDetect.value = res.data || null;
    } catch {
      rediscoverDetect.value = null;
    } finally {
      rediscoverDetecting.value = false;
    }
  };

  const onRediscoverSubmit = async (): Promise<boolean> => {
    if (!rediscoverRecord.value) {
      return false;
    }
    try {
      await rediscoverLocal({
        id: rediscoverRecord.value.id,
        host: rediscoverForm.host,
      });
      Message.success(t('serverList.rediscoverSuccess'));
      loadData();
      return true;
    } catch {
      // 请求层已统一提示
      return false;
    }
  };

  const onTestSsh = async (record: ServerItem) => {
    testingId.value = record.id;
    try {
      const res = await testSsh(record.id);
      if (res.data?.success) {
        Message.success(t('serverList.testSuccess'));
      } else {
        Message.error(t('serverList.testFailed'));
      }
    } catch {
      // 请求层已统一提示
    } finally {
      testingId.value = null;
    }
  };

  // 抽屉内测试连接：编辑且未重填凭据时按已存凭据测试，否则按表单参数测试
  const onTestConnection = async () => {
    if (isEdit.value && !form.credential) {
      if (!editingId.value) {
        return;
      }
      testingForm.value = true;
      try {
        const res = await testSsh(editingId.value);
        if (res.data?.success) {
          Message.success(t('serverList.testSuccess'));
        } else {
          Message.error(t('serverList.testFailed'));
        }
      } catch {
        // 请求层已统一提示
      } finally {
        testingForm.value = false;
      }
      return;
    }
    const errors = await formRef.value?.validate([
      'host',
      'sshPort',
      'sshUser',
      'credential',
    ]);
    if (errors) {
      return;
    }
    testingForm.value = true;
    try {
      const res = await testSshByParams({
        host: form.host,
        sshPort: form.sshPort,
        sshUser: form.sshUser,
        authType: form.authType,
        credential: form.credential,
      });
      if (res.data?.success) {
        Message.success(t('serverList.testSuccess'));
      } else {
        Message.error(t('serverList.testFailed'));
      }
    } catch {
      // 请求层已统一提示
    } finally {
      testingForm.value = false;
    }
  };

  const onDelete = async (record: ServerItem) => {
    try {
      await deleteServer(record.id);
      Message.success(t('serverList.deleteSuccess'));
      loadData();
    } catch {
      // 请求层已统一提示
    }
  };

  /** 删除前输入服务器名称二次确认（先查引用：有服务引用/归属工具链时在确认框追加警告，工具链将随服务器一并删除） */
  const onConfirmDelete = async (record: ServerItem) => {
    let content = t('serverList.deleteConfirm');
    try {
      const { data } = await checkServerDelete(record.id);
      if (data && (data.serviceCount > 0 || data.toolchainCount > 0)) {
        content += t('serverList.deleteCheckWarn', {
          serviceCount: data.serviceCount,
          serviceNames: data.serviceNames.join('、'),
          toolchainCount: data.toolchainCount,
        });
      }
    } catch {
      // 引用检查失败不阻塞删除确认
    }
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content,
      keyword: record.name,
    });
    if (ok) {
      await onDelete(record);
    }
  };

  onMounted(async () => {
    await loadData();
    loadEnvs();
    // 深链：命令面板“跳转监控”（monitor=auto 打开第一台启用服务器，或 monitor=<id>）
    const monitorQuery = String(route.query.monitor || '');
    if (monitorQuery) {
      const target =
        monitorQuery === 'auto'
          ? tableData.value.find((item) => item.status === 1) ||
            tableData.value[0]
          : tableData.value.find((item) => String(item.id) === monitorQuery);
      if (target) {
        openMonitor(target);
      }
    }
  });

  // 卸载时清理计时器，避免弹窗关闭后 setInterval 泄漏
  onBeforeUnmount(stopCleanupTimer);
</script>

<style scoped lang="less">
  .server-list {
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

    .env-none {
      color: var(--color-text-3);
    }
  }

  .local-edit-alert {
    margin-bottom: 16px;
  }

  // 操作列按钮不折行（按钮整体/按钮内文字均单行）
  :deep(.op-btn) {
    flex-shrink: 0;
    white-space: nowrap;
  }

  // 下拉菜单内容 teleport 到 body，样式置于 scoped 顶层
  .danger-option {
    color: rgb(var(--red-6));
  }

  .env-check-list {
    .env-check-item {
      display: flex;
      gap: 12px;
      align-items: center;
      padding: 10px 12px;
      border-bottom: 1px solid var(--color-border-2);

      &:last-child {
        border-bottom: none;
      }

      .env-check-name {
        width: 120px;
        font-weight: 500;
      }

      .env-check-version {
        flex: 1;
        overflow: hidden;
        color: #86909c;
        font-size: 12px;
        font-family: 'JetBrains Mono', Consolas, monospace;
        white-space: nowrap;
        text-overflow: ellipsis;
      }
    }
  }

  .env-check-footer {
    display: flex;
    justify-content: flex-end;
    margin-top: 12px;
  }

  .compose-ps {
    max-height: 480px;
    margin: 0;
    padding: 12px;
    overflow: auto;
    color: #c9d1d9;
    font-size: 12px;
    font-family: 'JetBrains Mono', Consolas, monospace;
    line-height: 20px;
    white-space: pre-wrap;
    word-break: break-all;
    background-color: #1d2129;
    border-radius: 4px;
  }

  // 磁盘清理弹窗
  .disk-head {
    margin-top: 2px;
    color: var(--color-text-3);
    font-size: 12px;
  }

  .disk-toolbar {
    display: flex;
    flex-wrap: wrap;
    gap: 8px 16px;
    align-items: center;
    margin-bottom: 8px;

    .disk-selected {
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .disk-fail-list {
    margin: 6px 0 0;
    padding-left: 18px;
    font-size: 12px;
  }

  .img-none {
    color: var(--color-text-3);
    font-style: italic;
  }
</style>
