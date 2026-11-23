<template>
  <div class="toolchain-list">
    <a-card class="general-card" :title="t('toolchainList.title')">
      <a-tabs v-model:active-key="activeTab" @change="onTabChange">
        <!-- 构建工具链纳管 -->
        <a-tab-pane key="toolchains" :title="t('toolchainList.tabToolchains')">
          <!-- 搜索栏 -->
          <div class="filter-bar">
            <a-input
              v-model="query.name"
              :placeholder="t('toolchainList.namePlaceholder')"
              allow-clear
              style="width: 200px"
              @clear="search"
              @press-enter="search"
            />
            <a-select
              v-model="query.type"
              :placeholder="t('toolchainList.typePlaceholder')"
              allow-clear
              style="width: 160px"
              @change="search"
            >
              <a-option
                v-for="item in TOOLCHAIN_TYPES"
                :key="item"
                :value="item"
              >
                {{ typeLabel(item) }}
              </a-option>
            </a-select>
            <a-select
              v-model="query.status"
              :placeholder="t('toolchainList.statusPlaceholder')"
              allow-clear
              style="width: 140px"
              @change="search"
            >
              <a-option :value="1">{{
                t('toolchainList.statusEnabled')
              }}</a-option>
              <a-option :value="0">{{
                t('toolchainList.statusDisabled')
              }}</a-option>
            </a-select>
            <a-select
              v-model="query.serverId"
              :placeholder="t('toolchainList.machinePlaceholder')"
              allow-clear
              :format-label="formatMachineLabel"
              style="width: 240px"
              @change="search"
            >
              <a-option v-if="localServerOption" :value="localServerOption.id">
                <div class="machine-option">
                  <span>{{
                    localServerOption?.name || localMachineLabel()
                  }}</span>
                  <a-tag color="green" size="small">{{
                    t('serverList.machineLocal')
                  }}</a-tag>
                  <span v-if="localServerOption" class="machine-host">{{
                    machineHostText(localServerOption)
                  }}</span>
                </div>
              </a-option>
              <a-option
                v-for="srv in builderOptions"
                :key="srv.id"
                :value="srv.id"
              >
                <div class="machine-option">
                  <span>{{ srv.name }}</span>
                  <a-tag color="arcoblue" size="small">{{
                    t('serverList.machineRemote')
                  }}</a-tag>
                  <span class="machine-host">{{ machineHostText(srv) }}</span>
                </div>
              </a-option>
            </a-select>
            <a-button type="primary" @click="search">
              <template #icon><icon-search /></template>
              {{ t('toolchainList.search') }}
            </a-button>
            <a-button
              v-permission="['toolchain:edit']"
              :loading="reProbing"
              @click="onReProbeAll"
            >
              <template #icon><icon-sync /></template>
              {{ t('toolchainList.reProbeAll') }}
            </a-button>
            <!-- 自动探测：独立入口（不依赖表单），带入筛选栏的机器/类型上下文 -->
            <a-button
              v-permission="['toolchain:edit']"
              type="outline"
              @click="openDetect"
            >
              <template #icon><icon-search /></template>
              {{ t('toolchainList.autoDetect') }}
            </a-button>
            <a-button
              v-permission="['toolchain:edit']"
              type="primary"
              status="success"
              @click="openCreate"
            >
              <template #icon><icon-plus /></template>
              {{ t('toolchainList.create') }}
            </a-button>
          </div>

          <!-- 表格 -->
          <a-table
            :data="tableData"
            :loading="loading"
            :pagination="pagination"
            :scroll="{ x: 1740 }"
            @page-change="onPageChange"
            @page-size-change="onPageSizeChange"
          >
            <template #columns>
              <a-table-column
                :title="t('toolchainList.colName')"
                data-index="name"
                :width="160"
                align="center"
              />
              <a-table-column
                :title="t('toolchainList.colMachine')"
                :width="140"
                align="center"
              >
                <template #cell="{ record }">
                  <a-tag
                    v-if="record.serverId"
                    size="small"
                    :color="
                      isLocalServerId(record.serverId) ? 'green' : 'purple'
                    "
                    >{{ record.serverName || '-' }}</a-tag
                  >
                  <!-- 兜底：归属机器被删时（正常已被级联清理工具链）回退固定文案 -->
                  <a-tag v-else size="small">{{
                    localServerOption?.name || t('toolchainList.localMachine')
                  }}</a-tag>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colType')"
                :width="110"
                align="center"
              >
                <template #cell="{ record }">
                  <a-tag :color="TYPE_COLORS[record.type] || 'gray'">{{
                    typeLabel(record.type)
                  }}</a-tag>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colHomePath')"
                data-index="homePath"
                :width="240"
                ellipsis
                tooltip
                align="center"
              />
              <a-table-column
                :title="t('toolchainList.colVersion')"
                :width="220"
                ellipsis
                tooltip
                align="center"
              >
                <template #cell="{ record }">
                  <span class="version-text">{{
                    displayVersion(record.version)
                  }}</span>
                  <a-tooltip
                    v-if="failedMap[record.id] || record.lastProbeOk === false"
                    :content="
                      failedMap[record.id] || record.lastProbeError || ''
                    "
                  >
                    <a-tag size="small" color="red" class="probe-failed-tag">
                      {{ t('toolchainList.probeFailed') }}
                    </a-tag>
                  </a-tooltip>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colStatus')"
                :width="90"
                align="center"
              >
                <template #cell="{ record }">
                  <StatusTag
                    kind="enabled"
                    :value="record.status"
                    :label-on="t('toolchainList.statusEnabled')"
                    :label-off="t('toolchainList.statusDisabled')"
                  />
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colUsage')"
                :width="130"
                align="center"
              >
                <template #cell="{ record }">
                  <a-tooltip
                    v-if="(usageMap[record.id] || []).length"
                    :content="(usageMap[record.id] || []).join('、')"
                  >
                    <a-tag size="small" color="arcoblue">
                      {{
                        t('toolchainList.usageCount', {
                          count: (usageMap[record.id] || []).length,
                        })
                      }}
                    </a-tag>
                  </a-tooltip>
                  <span v-else class="usage-none">-</span>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colRemark')"
                data-index="remark"
                ellipsis
                tooltip
                align="center"
              />
              <a-table-column
                :title="t('toolchainList.colUpdatedAt')"
                data-index="updatedAt"
                :width="170"
                align="center"
              />
              <a-table-column
                :title="t('toolchainList.colLastProbed')"
                :width="150"
                align="center"
              >
                <template #cell="{ record }">{{
                  record.lastProbedAt || '-'
                }}</template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colOperation')"
                :width="210"
                :fixed="'right'"
                align="center"
              >
                <template #cell="{ record }">
                  <a-button
                    v-if="has(['toolchain:edit'])"
                    size="mini"
                    type="text"
                    :loading="String(probingId) === String(record.id)"
                    @click="onReProbe(record)"
                  >
                    {{ t('toolchainList.reProbe') }}
                  </a-button>
                  <a-button
                    v-if="has(['toolchain:edit'])"
                    size="mini"
                    type="text"
                    @click="openEdit(record)"
                    >{{ t('toolchainList.edit') }}</a-button
                  >
                  <a-button
                    v-if="has(['toolchain:delete'])"
                    size="mini"
                    type="text"
                    status="danger"
                    @click="onConfirmDelete(record)"
                    >{{ t('toolchainList.delete') }}</a-button
                  >
                </template>
              </a-table-column>
            </template>
          </a-table>
        </a-tab-pane>

        <!-- 基础环境（运行时工具探测与安装） -->
        <a-tab-pane
          v-if="has(['toolchain:edit'])"
          key="base-env"
          :title="t('toolchainList.tabBaseEnv')"
        >
          <!-- 机器健康卡片总览：一眼看出哪台机器缺什么 -->
          <div class="env-overview">
            <div class="env-overview-head">
              <span class="env-overview-title">{{
                t('toolchainList.baseEnvOverview')
              }}</span>
              <a-button
                size="small"
                :loading="detectAllLoading"
                @click="loadBaseEnvAll"
              >
                <template #icon><icon-sync /></template>
                {{ t('toolchainList.baseEnvDetectAll') }}
              </a-button>
            </div>
            <a-spin
              v-if="detectAllLoading"
              class="env-cards-loading"
              :loading="detectAllLoading"
            />
            <div v-else-if="visibleBaseEnvMachines.length" class="env-cards">
              <div
                v-for="machine in visibleBaseEnvMachines"
                :key="machine.serverId ?? 0"
                class="env-card"
                :class="{
                  active:
                    String(machineId || 0) === String(machine.serverId ?? 0),
                }"
                @click="selectMachineCard(machine)"
              >
                <div class="env-card-head">
                  <span class="env-card-name">{{ machine.serverName }}</span>
                  <a-tooltip
                    v-if="machine.isLocal && machine.inContainer"
                    :content="t('toolchainList.envContainerHint')"
                  >
                    <a-tag size="small" color="orange">{{
                      t('toolchainList.envContainerTag')
                    }}</a-tag>
                  </a-tooltip>
                </div>
                <a-tooltip v-if="machine.error" :content="machine.error">
                  <div class="env-card-tools">
                    <a-tag size="small" color="red">
                      {{
                        machine.isLocal
                          ? t('toolchainList.baseEnvProbeFailed')
                          : t('toolchainList.baseEnvUnreachable')
                      }}
                    </a-tag>
                  </div>
                </a-tooltip>
                <div v-else class="env-card-tools">
                  <div
                    v-for="item in machine.items"
                    :key="item.key"
                    class="env-card-tool"
                  >
                    <span class="tool-dot" :class="toolStatusClass(item)" />
                    <span class="tool-name">{{ baseEnvName(item.key) }}</span>
                  </div>
                </div>
              </div>
            </div>
            <a-alert v-else type="info" class="env-overview-empty">
              {{ t('toolchainList.baseEnvOverviewEmpty') }}
            </a-alert>
          </div>

          <!-- 选中机器的详情表格 -->
          <div class="filter-bar">
            <a-select
              v-model="machineId"
              style="width: 240px"
              :format-label="formatMachineLabel"
              @change="loadBaseEnv"
            >
              <a-option v-if="localServerOption" :value="localServerOption.id">
                <div class="machine-option">
                  <span>{{
                    localServerOption?.name || localMachineLabel()
                  }}</span>
                  <a-tag color="green" size="small">{{
                    t('serverList.machineLocal')
                  }}</a-tag>
                  <span v-if="localServerOption" class="machine-host">{{
                    machineHostText(localServerOption)
                  }}</span>
                </div>
              </a-option>
              <a-option
                v-for="srv in builderOptions"
                :key="srv.id"
                :value="srv.id"
              >
                <div class="machine-option">
                  <span>{{ srv.name }}</span>
                  <a-tag color="arcoblue" size="small">{{
                    t('serverList.machineRemote')
                  }}</a-tag>
                  <span class="machine-host">{{ machineHostText(srv) }}</span>
                </div>
              </a-option>
            </a-select>
            <a-button
              type="primary"
              :loading="baseEnvLoading"
              @click="loadBaseEnv"
            >
              <template #icon><icon-refresh /></template>
              {{ t('toolchainList.baseEnvDetect') }}
            </a-button>
            <span class="detect-tip">{{ t('toolchainList.baseEnvHint') }}</span>
          </div>
          <a-table
            :data="baseEnvRows"
            :loading="baseEnvLoading"
            :pagination="false"
          >
            <template #columns>
              <a-table-column
                :title="t('toolchainList.baseEnvColTool')"
                :width="180"
                align="center"
              >
                <template #cell="{ record }">{{
                  baseEnvName(record.key)
                }}</template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colStatus')"
                :width="200"
                align="center"
              >
                <template #cell="{ record }">
                  <a-tag v-if="installingKey === record.key" color="orange">
                    <a-tooltip
                      v-if="installMessages[record.key]"
                      :content="installMessages[record.key]"
                    >
                      <span>{{ t('toolchainList.baseEnvInstalling') }}</span>
                    </a-tooltip>
                    <span v-else>{{
                      t('toolchainList.baseEnvInstalling')
                    }}</span>
                  </a-tag>
                  <a-tag v-else-if="record.installed" color="green">{{
                    t('toolchainList.baseEnvInstalled')
                  }}</a-tag>
                  <a-tag v-else color="red">{{
                    t('toolchainList.baseEnvMissing')
                  }}</a-tag>
                  <a-tag
                    v-if="
                      record.key === 'docker' &&
                      record.installed &&
                      record.daemonOk === false
                    "
                    color="orange"
                  >
                    {{ t('toolchainList.baseEnvDaemonDown') }}
                  </a-tag>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colVersion')"
                ellipsis
                tooltip
                align="center"
              >
                <template #cell="{ record }">
                  <span class="version-text">{{
                    displayVersion(record.version)
                  }}</span>
                </template>
              </a-table-column>
              <a-table-column
                :title="t('toolchainList.colOperation')"
                :width="220"
                align="center"
              >
                <template #cell="{ record }">
                  <a-button
                    v-if="record.installable"
                    size="mini"
                    type="text"
                    status="warning"
                    :loading="installingKey === record.key"
                    @click="onBaseEnvInstall(record)"
                  >
                    {{ t('toolchainList.baseEnvInstall') }}
                  </a-button>
                  <a-button
                    v-if="
                      !record.installed &&
                      (record.guideCommand || record.guideUrl)
                    "
                    size="mini"
                    type="text"
                    @click="openGuide(record)"
                  >
                    {{ t('toolchainList.baseEnvGuide') }}
                  </a-button>
                </template>
              </a-table-column>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <!-- 新增/编辑抽屉 -->
    <a-drawer
      v-model:visible="drawerVisible"
      :title="
        isEdit ? t('toolchainList.editTitle') : t('toolchainList.createTitle')
      "
      :width="480"
      unmount-on-close
    >
      <a-form ref="formRef" :model="form" layout="vertical">
        <a-form-item
          field="name"
          :label="t('toolchainList.colName')"
          :rules="[
            { required: true, message: t('toolchainList.nameRequired') },
          ]"
        >
          <a-input v-model="form.name" :max-length="64" placeholder="jdk-21" />
        </a-form-item>
        <a-form-item
          field="serverId"
          :label="t('toolchainList.colMachine')"
          :help="t('toolchainList.machineHint')"
        >
          <a-select v-model="form.serverId" :format-label="formatMachineLabel">
            <a-option v-if="localServerOption" :value="localServerOption.id">
              <div class="machine-option">
                <span>{{
                  localServerOption?.name || localMachineLabel()
                }}</span>
                <a-tag color="green" size="small">{{
                  t('serverList.machineLocal')
                }}</a-tag>
                <span v-if="localServerOption" class="machine-host">{{
                  machineHostText(localServerOption)
                }}</span>
              </div>
            </a-option>
            <a-option
              v-for="srv in builderOptions"
              :key="srv.id"
              :value="srv.id"
            >
              <div class="machine-option">
                <span>{{ srv.name }}</span>
                <a-tag color="arcoblue" size="small">{{
                  t('serverList.machineRemote')
                }}</a-tag>
                <span class="machine-host">{{ machineHostText(srv) }}</span>
              </div>
            </a-option>
          </a-select>
        </a-form-item>
        <!-- 容器化部署时「本机」=容器环境：添加本机工具链前明确告知，避免与宿主机混淆 -->
        <a-alert v-if="isLocalServerId(form.serverId) && platformInContainer" type="info">
          {{ t('toolchainList.localContainerHint') }}
        </a-alert>
        <a-form-item
          field="type"
          :label="t('toolchainList.colType')"
          :rules="[
            { required: true, message: t('toolchainList.typeRequired') },
          ]"
        >
          <a-select v-model="form.type">
            <a-option v-for="item in TOOLCHAIN_TYPES" :key="item" :value="item">
              {{ typeLabel(item) }}
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item
          field="homePath"
          :label="t('toolchainList.colHomePath')"
          :rules="[
            { required: true, message: t('toolchainList.homePathRequired') },
          ]"
          :help="t('toolchainList.homePathHint')"
        >
          <div class="home-path-row">
            <a-input
              v-model="form.homePath"
              :max-length="255"
              placeholder="/opt/jdk-21"
              @press-enter="onVerifyHomePath"
            />
            <!-- 验证：保存前在所属机器上试探测该路径，失败原因前置展示 -->
            <a-button
              type="outline"
              :loading="verifying"
              @click="onVerifyHomePath"
            >
              <template #icon><icon-check-circle /></template>
              {{ t('toolchainList.verify') }}
            </a-button>
          </div>
        </a-form-item>
        <!-- 保存前验证结果：成功回显探测到的版本，失败给出原因（同一套保存探测逻辑） -->
        <a-alert v-if="verifyResult?.ok" type="success">
          {{ t('toolchainList.versionDetected') }}:
          {{ verifyResult.version || '-' }}
        </a-alert>
        <a-alert v-else-if="verifyResult && !verifyResult.ok" type="error">
          {{ verifyResult.error }}
        </a-alert>
        <a-form-item field="status" :label="t('toolchainList.colStatus')">
          <a-switch
            v-model="form.statusEnabled"
            :checked-value="true"
            :unchecked-value="false"
          />
        </a-form-item>
        <a-form-item field="remark" :label="t('toolchainList.colRemark')">
          <a-textarea
            v-model="form.remark"
            :max-length="255"
            :auto-size="{ minRows: 2, maxRows: 4 }"
          />
        </a-form-item>
        <!-- 历史缺陷曾把探测错误文本存为版本号（管道吞退出码）：按警告展示并引导登记 JDK 后重探 -->
        <a-alert v-if="editingVersionLooksError" type="warning">
          {{ t('toolchainList.versionDetected') }}: {{ editingVersion }}
          <div class="version-hint">{{
            t('toolchainList.versionErrorHint')
          }}</div>
        </a-alert>
        <a-alert v-else-if="editingVersion" type="success"
          >{{ t('toolchainList.versionDetected') }}:
          {{ editingVersion }}</a-alert
        >
        <a-alert v-else-if="isJvmType(form.type)" type="info">{{
          t('toolchainList.detectJvmHint')
        }}</a-alert>
      </a-form>
      <template #footer>
        <a-space>
          <a-button @click="drawerVisible = false">{{
            t('toolchainList.cancel')
          }}</a-button>
          <a-button type="primary" :loading="saving" @click="onSave">{{
            t('toolchainList.save')
          }}</a-button>
        </a-space>
      </template>
    </a-drawer>

    <!-- 自动探测：列出机器上发现的安装目录，可单条回填或勾选批量纳管 -->
    <a-modal
      v-model:visible="detectVisible"
      :title="t('toolchainList.detectTitle')"
      width="min(920px, 94vw)"
      :footer="false"
      unmount-on-close
    >
      <div class="detect-panel">
        <div class="detect-head">
          <div class="detect-bar">
            <a-select
              v-model="machineId"
              style="width: 240px"
              :format-label="formatMachineLabel"
            >
              <a-option v-if="localServerOption" :value="localServerOption.id">
                <div class="machine-option">
                  <span>{{
                    localServerOption?.name || localMachineLabel()
                  }}</span>
                  <a-tag color="green" size="small">{{
                    t('serverList.machineLocal')
                  }}</a-tag>
                  <span v-if="localServerOption" class="machine-host">{{
                    machineHostText(localServerOption)
                  }}</span>
                </div>
              </a-option>
              <a-option
                v-for="srv in builderOptions"
                :key="srv.id"
                :value="srv.id"
              >
                <div class="machine-option">
                  <span>{{ srv.name }}</span>
                  <a-tag color="arcoblue" size="small">{{
                    t('serverList.machineRemote')
                  }}</a-tag>
                  <span class="machine-host">{{ machineHostText(srv) }}</span>
                </div>
              </a-option>
            </a-select>
            <a-select
              v-model="detectType"
              allow-clear
              :placeholder="t('toolchainList.detectTypeAll')"
              style="width: 160px"
            >
              <a-option
                v-for="item in TOOLCHAIN_TYPES"
                :key="item"
                :value="item"
                >{{ typeLabel(item) }}</a-option
              >
            </a-select>
            <a-button type="primary" :loading="detecting" @click="runDetect">
              <template #icon><icon-search /></template>
              {{ t('toolchainList.detectStart') }}
            </a-button>
          </div>
          <div class="detect-tip">{{ t('toolchainList.detectHint') }}</div>
        </div>
        <a-alert
          v-if="isLocalServerId(machineId) && platformInContainer"
          type="info"
          class="detect-alert"
        >
          {{ t('toolchainList.localContainerHint') }}
        </a-alert>

        <a-alert
          v-if="!detecting && detectRows.length === 0"
          type="info"
          class="detect-alert"
        >
          {{ t('toolchainList.detectEmpty') }}
        </a-alert>
        <a-table
          v-else
          v-model:selected-keys="selectedPaths"
          :data="detectRows"
          :loading="detecting"
          :pagination="false"
          :row-selection="{ type: 'checkbox' }"
          :scroll="{ y: 320 }"
          row-key="key"
        >
          <template #columns>
            <a-table-column
              :title="t('toolchainList.colType')"
              :width="92"
              align="center"
            >
              <template #cell="{ record }">
                <a-tag :color="TYPE_COLORS[record.type] || 'gray'">{{
                  typeLabel(record.type)
                }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('toolchainList.colHomePath')"
              data-index="homePath"
              ellipsis
              tooltip
            />
            <a-table-column
              :title="t('toolchainList.colVersion')"
              :width="170"
              ellipsis
              tooltip
              align="center"
            >
              <template #cell="{ record }">
                <span class="detect-mono">{{
                  displayVersion(record.version)
                }}</span>
              </template>
            </a-table-column>
            <a-table-column
              :title="t('toolchainList.detectSource')"
              :width="140"
              ellipsis
              tooltip
              align="center"
            >
              <template #cell="{ record }">{{ sourceLabel(record) }}</template>
            </a-table-column>
            <a-table-column
              :title="t('toolchainList.colStatus')"
              :width="88"
              align="center"
            >
              <template #cell="{ record }">
                <a-tag v-if="record.registered" size="small" color="gray">{{
                  t('toolchainList.detectRegistered')
                }}</a-tag>
                <a-tag v-else size="small" color="green">{{
                  t('toolchainList.detectNew')
                }}</a-tag>
              </template>
            </a-table-column>
          </template>
        </a-table>

        <div class="detect-footer">
          <span class="detect-selected">{{
            t('toolchainList.detectSelected', { count: selectedPaths.length })
          }}</span>
          <a-space>
            <a-button @click="detectVisible = false">{{
              t('toolchainList.cancel')
            }}</a-button>
            <a-button
              type="primary"
              :loading="batchAdding"
              :disabled="selectedPaths.length === 0"
              @click="onBatchAdd"
            >
              {{ t('toolchainList.detectBatchAdd') }}
            </a-button>
          </a-space>
        </div>
      </div>
    </a-modal>

    <!-- 基础环境安装指引 -->
    <a-modal
      v-model:visible="guideVisible"
      :title="guideItem ? baseEnvName(guideItem.key) : ''"
      width="560px"
      :footer="false"
      unmount-on-close
    >
      <div class="guide-panel">
        <a-alert type="info">{{ t('toolchainList.baseEnvGuideTip') }}</a-alert>
        <div v-if="guideItem?.guideCommand" class="guide-cmd">
          <span class="guide-label">{{
            t('toolchainList.baseEnvGuideCommand')
          }}</span>
          <code class="guide-code">{{ guideItem.guideCommand }}</code>
          <a-button
            size="mini"
            type="text"
            @click="copyText(guideItem.guideCommand)"
          >
            {{ t('toolchainList.baseEnvCopy') }}
          </a-button>
        </div>
        <div v-if="guideItem?.guideUrl" class="guide-link">
          <a :href="guideItem.guideUrl" target="_blank" rel="noopener">
            {{ t('toolchainList.baseEnvGuideDoc') }} →
          </a>
        </div>
      </div>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
  import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import useQueryPersist from '@/hooks/query-persist';
  import usePermission from '@/hooks/permission';
  import StatusTag from '@/components/status-tag/index.vue';
  import { Message, Modal } from '@arco-design/web-vue';
  import { pageServers, detectLocal, type ServerItem } from '@/api/server';
  import { confirmByInput } from '@/utils/confirm-input';
  import { copyToClipboard } from '@/utils/clipboard';
  import type { Id } from '@/api/id';
  import {
    pageToolchains,
    saveToolchain,
    deleteToolchain,
    reProbeToolchain,
    verifyToolchain,
    detectToolchains,
    batchAddToolchains,
    toolchainUsage,
    reProbeAllToolchains,
    detectBaseEnv,
    detectBaseEnvAll,
    installBaseEnv,
    baseEnvInstallStatus,
    type ToolchainItem,
    type ToolchainSaveData,
    type ToolchainDetectCandidate,
    type ToolchainBatchItem,
    type BaseEnvItem,
    type BaseEnvMachine,
    type ToolchainVerifyResult,
  } from '@/api/toolchain';

  const TOOLCHAIN_TYPES = ['jdk', 'maven', 'node', 'gradle'];

  const TYPE_COLORS: Record<string, string> = {
    jdk: 'arcoblue',
    maven: 'purple',
    node: 'green',
    gradle: 'orange',
  };

  /** 探测来源 → 文案 key */
  const SOURCE_KEYS: Record<string, string> = {
    env: 'toolchainList.detectSourceEnv',
    path: 'toolchainList.detectSourcePath',
    scan: 'toolchainList.detectSourceScan',
  };

  const { t } = useI18n();
  const { has } = usePermission();
  const loading = ref(false);
  const saving = ref(false);
  const activeTab = ref('toolchains');
  const drawerVisible = ref(false);
  const isEdit = ref(false);
  const editingId = ref<Id | null>(null);
  const editingVersion = ref('');

  /** JVM 类工具链（Maven/Gradle）探测依赖 JAVA_HOME */
  const JVM_TYPES = ['maven', 'gradle'];
  const isJvmType = (type: string) => JVM_TYPES.includes(type);
  /** 错误样文本识别：历史缺陷曾把探测失败的报错（如 JAVA_HOME 错误）存成版本号 */
  const looksLikeProbeError = (version: string) =>
    /JAVA_HOME|not defined|not found|error|exception|失败|错误|无法|拒绝/i.test(
      version
    );
  const editingVersionLooksError = computed(() =>
    looksLikeProbeError(editingVersion.value)
  );
  const tableData = ref<ToolchainItem[]>([]);
  const probingId = ref<Id | null>(null);
  const formRef = ref();
  const serverOptions = ref<ServerItem[]>([]);

  /**
   * 可作为构建机的服务器：用途为「仅构建」或「两者」（工具链路径与机器一一对应）
   * 排除 is_local=1 记录：平台本机改由 localServerOption 单列展示（真实 id），避免与构建机重复
   */
  const builderOptions = computed(() =>
    serverOptions.value.filter(
      (item) =>
        !item.isLocal && (item.role === 'builder' || item.role === 'both')
    )
  );

  /** 平台本机记录（与服务器列表同源）：下拉选项按列表格式展示名称/类型/主机，记录被删时回退固定文案 */
  const localServerOption = computed(() =>
    serverOptions.value.find((item) => item.isLocal === 1)
  );

  /** 判断某 serverId 是否为平台本机（is_local=1 记录的真实 id）：容器提示、表格配色等复用 */
  const isLocalServerId = (id: Id | null | undefined) =>
    !!localServerOption.value && String(id) === String(localServerOption.value.id);

  /**
   * 默认机器：平台本机即 is_local=1 那条记录，有则用它（真实 id），否则选首个构建机；
   * 无任何可用机器时返回空串（探测/保存前对 machineId 有校验，后端亦拒绝空归属）
   */
  const defaultMachineId = computed<Id>(
    () => localServerOption.value?.id ?? builderOptions.value[0]?.id ?? ''
  );

  /** 主机展示与服务器列表 host 列一致：本机直接显示探测 IP，远程带 SSH 端口 */
  const machineHostText = (srv: ServerItem) =>
    srv.isLocal ? srv.host : `${srv.host}:${srv.sshPort}`;

  /** 选中后触发器显示名称 + IP（本地/远程 tag 仅在下拉面板展示，避免触发器文字堆叠） */
  const formatMachineLabel = (data: {
    value?: string | number | boolean | Record<string, unknown>;
  }) => {
    // 服务器 ID 是雪花 ID（字符串序列化），不能转 Number（丢失精度且严格比较不等），统一按字符串比较
    // 平台本机亦是 serverOptions 里的真实记录（is_local=1），无需再为哨兵 0 特殊处理
    const id = String(data?.value ?? '');
    if (!id) {
      return t('toolchainList.localMachine');
    }
    const srv = serverOptions.value.find((item) => String(item.id) === id);
    return srv ? `${srv.name}（${machineHostText(srv)}）` : `#${id}`;
  };

  const typeLabel = (type: string) => {
    const map: Record<string, string> = {
      jdk: t('toolchainList.typeJdk'),
      maven: t('toolchainList.typeMaven'),
      node: t('toolchainList.typeNode'),
      gradle: t('toolchainList.typeGradle'),
    };
    return map[type] || type;
  };

  /** 版本行去掉尾部构建哈希（如 Maven 的 "(2bd9f...)"），表格内更好读 */
  const displayVersion = (version: string | null | undefined) => {
    if (!version) {
      return '-';
    }
    return version.replace(/\s*\([0-9a-f]{7,}\)\s*$/i, '') || version;
  };

  const query = reactive({
    name: '',
    type: undefined as string | undefined,
    status: undefined as number | undefined,
    // 真实服务器 id（含平台本机记录），undefined 查全部（与后端 ToolchainListReq.serverId 约定一致）
    serverId: undefined as Id | undefined,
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
  useQueryPersist('toolchain', query);

  const defaultForm = () => ({
    name: '',
    // 归属机器真实 id（openCreate 会用 defaultMachineId 覆盖；平台本机亦是真实 id）
    serverId: '' as Id,
    type: 'jdk' as string,
    homePath: '',
    remark: '',
    statusEnabled: true,
  });
  const form = reactive(defaultForm());

  // ==================== 保存前路径验证 ====================

  const verifying = ref(false);
  const verifyResult = ref<ToolchainVerifyResult | null>(null);

  /** 机器/类型/路径任一变化后旧验证结果失效，清空避免误导 */
  watch(
    () => [form.serverId, form.type, form.homePath],
    () => {
      verifyResult.value = null;
    }
  );

  /** 在所属机器上试探测当前填写的安装主目录（后端与保存同一套探测逻辑） */
  const onVerifyHomePath = async () => {
    if (!form.homePath.trim()) {
      Message.warning(t('toolchainList.homePathRequired'));
      return;
    }
    verifying.value = true;
    try {
      const res = await verifyToolchain({
        type: form.type,
        homePath: form.homePath,
        serverId: form.serverId,
      });
      verifyResult.value = res.data || null;
    } catch {
      // 请求层已统一提示
    } finally {
      verifying.value = false;
    }
  };

  const loadData = async () => {
    loading.value = true;
    try {
      const res = await pageToolchains({ ...query });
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
    editingVersion.value = '';
    verifyResult.value = null;
    Object.assign(form, defaultForm(), { serverId: defaultMachineId.value });
    drawerVisible.value = true;
  };

  const openEdit = (record: ToolchainItem) => {
    isEdit.value = true;
    editingId.value = record.id;
    editingVersion.value = record.version || '';
    verifyResult.value = null;
    Object.assign(form, {
      name: record.name,
      serverId: record.serverId ?? defaultMachineId.value,
      type: record.type,
      homePath: record.homePath,
      remark: record.remark,
      statusEnabled: record.status === 1,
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
      const data: ToolchainSaveData = {
        id: editingId.value || undefined,
        name: form.name,
        serverId: form.serverId,
        type: form.type,
        homePath: form.homePath,
        remark: form.remark,
        status: form.statusEnabled ? 1 : 0,
      };
      const res = await saveToolchain(data);
      editingVersion.value = res.data?.version || '';
      Message.success(t('toolchainList.saveSuccess'));
      drawerVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      saving.value = false;
    }
  };

  const reProbing = ref(false);
  /** 重探失败的工具链（工具可能已被移动/卸载，构建会失败）ID → 错误原因 */
  const failedMap = ref<Record<string, string>>({});

  const onReProbe = async (record: ToolchainItem) => {
    probingId.value = record.id;
    try {
      const res = await reProbeToolchain(record.id);
      record.version = res.data?.version || null;
      record.lastProbedAt = res.data?.lastProbedAt || null;
      record.lastProbeOk = true; // 持久化状态同步，红标随响应消失
      record.lastProbeError = null;
      delete failedMap.value[String(record.id)]; // 重探成功后清除失败标记
      Message.success(
        t('toolchainList.reProbeSuccess', { version: res.data?.version || '-' })
      );
    } catch {
      // 请求层已统一提示
    } finally {
      probingId.value = null;
    }
  };

  // ==================== 引用关系（防误删） ====================

  /** 工具链 ID → 引用服务名列表（表格徽标 + 删除确认展示） */
  const usageMap = ref<Record<string, string[]>>({});

  const loadUsage = async () => {
    try {
      const res = await toolchainUsage();
      const map: Record<string, string[]> = {};
      for (const item of res.data || []) {
        map[String(item.toolchainId)] = (item.services || []).map(
          (ref) => ref.serviceName
        );
      }
      usageMap.value = map;
    } catch {
      // 请求层已统一提示
    }
  };

  /** 引用该工具链的服务名；非空代表删除会连带改写这些服务的步骤配置 */
  const usedServices = (record: ToolchainItem): string[] =>
    usageMap.value[String(record.id)] || [];

  const onDelete = async (record: ToolchainItem) => {
    try {
      // 被引用时强制删除：确认框已列出引用服务，后端自动清理步骤中的 toolchainIds
      await deleteToolchain(record.id, usedServices(record).length > 0);
      Message.success(t('toolchainList.deleteSuccess'));
      loadData();
      loadUsage();
    } catch {
      // 请求层已统一提示
    }
  };

  /** 删除确认文案：被引用的工具链明确列出服务名，防止误删导致构建失败 */
  const deleteConfirmText = (record: ToolchainItem) => {
    const services = usedServices(record);
    if (services.length) {
      return t('toolchainList.deleteConfirmUsed', {
        services: services.join('、'),
      });
    }
    return t('toolchainList.deleteConfirm');
  };

  /**
   * 删除入口：被服务引用时要求输入工具链名称确认（后端会清理这些服务步骤里的 toolchainIds，
   * 误删一次就让相关构建全部失败）；未被引用的无连带影响，沿用轻量确认
   */
  const onConfirmDelete = async (record: ToolchainItem) => {
    if (!usedServices(record).length) {
      Modal.confirm({
        title: t('toolchainList.delete'),
        content: deleteConfirmText(record),
        okButtonProps: { status: 'danger' },
        onOk: () => onDelete(record),
      });
      return;
    }
    const ok = await confirmByInput({
      title: t('components.confirmInput.title'),
      content: deleteConfirmText(record),
      keyword: record.name,
    });
    if (ok) {
      await onDelete(record);
    }
  };

  // ==================== 批量重新探测（版本快照过期防护） ====================

  const onReProbeAll = async () => {
    reProbing.value = true;
    failedMap.value = {};
    try {
      const res = await reProbeAllToolchains();
      const results = res.data || [];
      const failed = results.filter((item) => !item.ok);
      for (const item of failed) {
        if (item.id) {
          failedMap.value[String(item.id)] = item.error || '';
        }
      }
      if (failed.length) {
        Message.warning(
          t('toolchainList.reProbeAllPartial', {
            ok: results.length - failed.length,
            total: results.length,
          })
        );
      } else {
        Message.success(
          t('toolchainList.reProbeAllSuccess', { count: results.length })
        );
      }
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      reProbing.value = false;
    }
  };

  // ==================== 自动探测 ====================

  /** 探测结果行（key 供表格选中标识使用） */
  type DetectRow = ToolchainDetectCandidate & { key: string };

  const detectVisible = ref(false);
  // 两个 tab 共享的机器选择（真实服务器 id，平台本机亦是真实 id）：工具链探测弹窗与基础环境切换不丢上下文
  const machineId = ref<Id>('');
  const detectType = ref<string | undefined>(undefined);
  const detectRows = ref<DetectRow[]>([]);
  const selectedPaths = ref<string[]>([]);
  const detecting = ref(false);
  const batchAdding = ref(false);

  // 当前可选机器 id 集合（平台本机记录 + 启用构建机，均为真实 id）
  const machineOptions = computed<Id[]>(() => {
    const ids: Id[] = [];
    if (localServerOption.value) {
      ids.push(localServerOption.value.id);
    }
    builderOptions.value.forEach((srv) => ids.push(srv.id));
    return ids;
  });

  // 机器记录增删导致默认机器/可选项变化时，把停留在失效机器的选择纠正到默认机器
  watch([defaultMachineId, machineOptions], ([val]) => {
    if (
      !machineOptions.value.some((id) => String(id) === String(machineId.value))
    ) {
      machineId.value = val;
    }
  });

  const sourceLabel = (record: ToolchainDetectCandidate) => {
    const base = t(SOURCE_KEYS[record.source] || SOURCE_KEYS.scan);
    return record.sourceDetail ? `${base}（${record.sourceDetail}）` : base;
  };

  /** 调用后端探测：平台本机直接扫，构建机经 SSH 批量扫 */
  const runDetect = async () => {
    // 无可用机器（machineId 为空/失效）时不扫描：平台本机亦是真实 id，不再有哨兵 0 语义
    if (!machineId.value) {
      detectRows.value = [];
      Message.info(t('toolchainList.detectEmpty'));
      return;
    }
    detecting.value = true;
    selectedPaths.value = [];
    try {
      const res = await detectToolchains({
        type: detectType.value || undefined,
        serverId: machineId.value,
      });
      detectRows.value = (res.data || []).map((item) => ({
        ...item,
        key: `${item.type}|${item.homePath}`,
      }));
      if (!detectRows.value.length) {
        Message.info(t('toolchainList.detectEmpty'));
      } else {
        // Maven/Gradle 候选版本为空通常因该机未登记 JDK 工具链（探测依赖 JAVA_HOME），引导先登记
        const jvmMissing = detectRows.value.some(
          (item) =>
            (item.type === 'maven' || item.type === 'gradle') && !item.version
        );
        if (jvmMissing) {
          Message.warning(t('toolchainList.detectJvmHint'));
        }
      }
    } catch {
      detectRows.value = [];
    } finally {
      detecting.value = false;
    }
  };

  /** 打开探测弹窗：带入筛选栏的机器与类型上下文（未筛选时默认平台本机），并立即探测一次 */
  const openDetect = () => {
    machineId.value = query.serverId ?? defaultMachineId.value;
    detectType.value = query.type;
    detectRows.value = [];
    detectVisible.value = true;
    runDetect();
  };

  /** 勾选项批量纳管：名称由后端按类型 + 版本生成，已纳管的路径由后端跳过 */
  const onBatchAdd = async () => {
    const picked = detectRows.value.filter(
      (item) => selectedPaths.value.includes(item.key) && !item.registered
    );
    if (!picked.length) {
      Message.warning(t('toolchainList.detectSelectRequired'));
      return;
    }
    const items: ToolchainBatchItem[] = picked.map((item) => ({
      type: item.type,
      homePath: item.homePath,
      version: item.version,
    }));
    batchAdding.value = true;
    try {
      const res = await batchAddToolchains({
        serverId: machineId.value,
        items,
      });
      Message.success(
        t('toolchainList.detectBatchSuccess', {
          count: (res.data || []).length,
        })
      );
      detectVisible.value = false;
      loadData();
    } catch {
      // 请求层已统一提示
    } finally {
      batchAdding.value = false;
    }
  };

  /** 平台是否运行于容器内：本机工具链选项需显式提示“本机=容器环境” */
  const platformInContainer = ref(false);
  const loadContainerState = async () => {
    // detectLocal 归 server:edit：无权限的只读角色不发该请求，避免进页面即触发 403
    if (!has(['server:edit'])) {
      return;
    }
    try {
      const res = await detectLocal();
      platformInContainer.value = res.data?.inContainer === true;
    } catch {
      platformInContainer.value = false;
    }
  };

  /** 构建机选项（启用中的构建机/两者服务器） */
  const loadBuilders = async () => {
    try {
      const res = await pageServers({ pageNum: 1, pageSize: 100, status: 1 });
      serverOptions.value = res.data?.list || [];
    } catch {
      // 请求层已统一提示
    }
  };

  // ==================== 基础环境（运行时工具探测与安装） ====================

  const baseEnvRows = ref<BaseEnvItem[]>([]);
  const baseEnvLoading = ref(false);
  const installingKey = ref<string | null>(null);
  /** 安装中的进度信息（后端轮询返回，行内展示） */
  const installMessages = ref<Record<string, string>>({});
  const guideVisible = ref(false);
  const guideItem = ref<BaseEnvItem | null>(null);
  let baseEnvLoaded = false; // 首次切到基础环境 tab 时才探测
  let installPolling = false; // 安装状态轮询开关（组件卸载时停止）

  /** 工具 key → 展示名 */
  const baseEnvName = (key: string) => {
    const map: Record<string, string> = {
      git: t('toolchainList.baseEnvGit'),
      docker: t('toolchainList.baseEnvDocker'),
      compose: t('toolchainList.baseEnvCompose'),
      gitbash: t('toolchainList.baseEnvGitBash'),
    };
    return map[key] || key;
  };

  /** 探测基础环境（平台本机直接探测，构建机经 SSH） */
  const loadBaseEnv = async () => {
    // 无可用机器（machineId 为空/失效）时不探测、清空：平台本机亦是真实 id
    if (!machineId.value) {
      baseEnvRows.value = [];
      return;
    }
    baseEnvLoading.value = true;
    try {
      const res = await detectBaseEnv({ serverId: machineId.value });
      baseEnvRows.value = res.data || [];
    } catch {
      baseEnvRows.value = [];
    } finally {
      baseEnvLoading.value = false;
    }
  };

  // ==================== 机器健康卡片总览 ====================

  const baseEnvMachines = ref<BaseEnvMachine[]>([]);
  const detectAllLoading = ref(false);

  /** 机器总览可见卡片：无内置平台本机记录时，彻底过滤掉平台本机（宿主机/平台容器）卡 */
  const visibleBaseEnvMachines = computed(() =>
    localServerOption.value
      ? baseEnvMachines.value
      : baseEnvMachines.value.filter((m) => !m.isLocal)
  );

  /** 「平台本机」选项/标签文案：与机器总览第一张卡名称一致（容器部署时后端返回「平台容器」） */
  const localMachineLabel = (): string =>
    baseEnvMachines.value.find((m) => m.isLocal)?.serverName ||
    t('toolchainList.localMachine');

  /** 全机探测（平台本机 + 启用构建机，4 并发；单台 SSH 失败标红不影响其他） */
  const loadBaseEnvAll = async () => {
    detectAllLoading.value = true;
    try {
      const res = await detectBaseEnvAll();
      baseEnvMachines.value = res.data || [];
    } catch {
      baseEnvMachines.value = [];
    } finally {
      detectAllLoading.value = false;
    }
  };

  /** 卡片内工具状态样式：绿=就绪 / 橙=docker daemon 未运行 / 红=未安装 */
  const toolStatusClass = (item: BaseEnvItem) => {
    if (item.installed && item.key === 'docker' && item.daemonOk === false) {
      return 'warn';
    }
    return item.installed ? 'ok' : 'missing';
  };

  /** 点击卡片：切换详情表格的机器上下文（与工具链探测弹窗共享） */
  const selectMachineCard = (machine: BaseEnvMachine) => {
    machineId.value = machine.serverId ?? defaultMachineId.value;
    loadBaseEnv();
  };

  /** 首次切到基础环境 tab 时自动探测详情与总览各一次 */
  const onTabChange = (key: string | number | boolean) => {
    if (key === 'base-env' && !baseEnvLoaded) {
      baseEnvLoaded = true;
      loadBaseEnv();
      loadBaseEnvAll();
    }
  };

  const openGuide = (record: BaseEnvItem) => {
    guideItem.value = record;
    guideVisible.value = true;
  };

  const copyText = async (text: string) => {
    try {
      await copyToClipboard(text);
      Message.success(t('toolchainList.baseEnvCopySuccess'));
    } catch {
      // 两条复制路径都不可用时不打扰用户：命令本身已展示，可手动选取
    }
  };

  /** 轮询安装状态：success/failed/idle 终止并重新探测 */
  const pollInstall = async (key: string) => {
    installPolling = true;
    try {
      while (installPolling) {
        // 后台安装耗时较长（winget 下载安装包），固定 2 秒间隔轮询
        await new Promise((resolve) => {
          setTimeout(resolve, 2000);
        });
        if (!installPolling) {
          break;
        }
        try {
          const res = await baseEnvInstallStatus({ key });
          const status = res.data?.status;
          if (res.data?.message) {
            installMessages.value[key] = res.data.message;
          }
          if (status === 'success') {
            Message.success(
              res.data?.message || t('toolchainList.baseEnvInstallDone')
            );
            break;
          }
          if (status === 'failed') {
            Message.error(
              res.data?.message || t('toolchainList.baseEnvInstallFailed')
            );
            break;
          }
          if (status === 'idle') {
            break; // 服务重启等异常情况，避免死轮询
          }
        } catch {
          break; // 状态查询失败，停止轮询
        }
      }
    } finally {
      installPolling = false;
      if (installingKey.value === key) {
        installingKey.value = null;
      }
      loadBaseEnv();
    }
  };

  /** 一键安装（确认后后台异步执行，轮询状态直到结束） */
  const onBaseEnvInstall = (record: BaseEnvItem) => {
    Modal.confirm({
      title: t('toolchainList.baseEnvInstallConfirmTitle', {
        name: baseEnvName(record.key),
      }),
      content: `${record.installCommand}\n\n${t(
        'toolchainList.baseEnvInstallConfirmTip'
      )}`,
      okText: t('toolchainList.baseEnvInstall'),
      cancelText: t('toolchainList.cancel'),
      hideCancel: false,
      onOk: async () => {
        try {
          await installBaseEnv({ key: record.key });
        } catch {
          return; // 请求层已统一提示
        }
        installingKey.value = record.key;
        pollInstall(record.key);
      },
    });
  };

  onUnmounted(() => {
    installPolling = false;
  });

  onMounted(() => {
    loadData();
    loadUsage();
    loadBuilders();
    loadContainerState();
  });
</script>

<style scoped lang="less">
  .toolchain-list {
    .filter-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 16px;
      align-items: center;
      margin-bottom: 16px;
    }

    .version-text {
      font-size: 12px;
      font-family: 'JetBrains Mono', Consolas, monospace;
    }

    .probe-failed-tag {
      margin-left: 4px;
      cursor: pointer;
    }

    .usage-none {
      color: var(--color-text-4);
    }

    // 机器健康卡片总览
    .env-overview {
      margin-bottom: 16px;

      .env-overview-head {
        display: flex;
        align-items: center;
        justify-content: space-between;
        margin-bottom: 8px;

        .env-overview-title {
          color: var(--color-text-2);
          font-weight: 500;
          font-size: 13px;
        }
      }

      .env-cards-loading {
        display: block;
        min-height: 72px;
      }

      .env-cards {
        display: flex;
        flex-wrap: wrap;
        gap: 8px;
      }

      .env-card {
        min-width: 220px;
        padding: 10px 14px;
        background-color: var(--color-fill-1);
        border: 1px solid transparent;
        border-radius: 6px;
        cursor: pointer;
        transition: border-color 0.2s;

        &:hover {
          border-color: var(--color-border-3);
        }

        &.active {
          background-color: var(--color-fill-2);
          border-color: rgb(var(--arcoblue-6));
        }

        .env-card-head {
          display: flex;
          gap: 6px;
          align-items: center;
          margin-bottom: 6px;

          .env-card-name {
            font-weight: 500;
            font-size: 13px;
          }
        }

        .env-card-tools {
          display: flex;
          flex-wrap: wrap;
          gap: 4px 12px;

          .env-card-tool {
            display: flex;
            gap: 4px;
            align-items: center;

            .tool-name {
              color: var(--color-text-2);
              font-size: 12px;
            }
          }
        }
      }

      .tool-dot {
        width: 8px;
        height: 8px;
        border-radius: 50%;

        &.ok {
          background-color: rgb(var(--green-6));
        }

        &.warn {
          background-color: rgb(var(--orange-6));
        }

        &.missing {
          background-color: rgb(var(--red-6));
        }
      }

      .env-overview-empty {
        margin-top: 4px;
      }
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }

  // 抽屉与弹窗内容会被 teleport 到 body，样式不能再嵌套在 .toolchain-list 下
  .home-path-row {
    display: flex;
    gap: 8px;
    align-items: center;
    width: 100%;

    :deep(.arco-btn) {
      flex-shrink: 0;
    }
  }

  // 探测版本警告中的引导提示（编辑抽屉内）
  .version-hint {
    margin-top: 4px;
    font-size: 12px;
    line-height: 1.5;
  }

  // 机器下拉选项（dropdown teleport 到 body，样式置于顶层）：名称 + 本地/远程 + 主机，与服务器列表一致
  .machine-option {
    display: flex;
    gap: 8px;
    align-items: center;

    .machine-host {
      margin-left: auto;
      color: var(--color-text-3);
      font-size: 12px;
      font-family: 'JetBrains Mono', Consolas, monospace;
    }
  }

  .guide-panel {
    display: flex;
    flex-direction: column;
    gap: 12px;

    .guide-cmd {
      display: flex;
      gap: 8px;
      align-items: center;

      .guide-label {
        flex-shrink: 0;
        color: var(--color-text-3);
        font-size: 12px;
      }

      .guide-code {
        flex: 1;
        padding: 6px 10px;
        overflow-x: auto;
        font-size: 12px;
        font-family: 'JetBrains Mono', Consolas, monospace;
        white-space: nowrap;
        background-color: var(--color-fill-2);
        border-radius: 4px;
      }
    }

    .guide-link {
      font-size: 13px;
    }
  }

  .detect-panel {
    display: flex;
    flex-direction: column;
    gap: 12px;

    .detect-head {
      display: flex;
      flex-direction: column;
      gap: 6px;
    }

    .detect-bar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 12px;
      align-items: center;
    }

    .detect-tip {
      color: var(--color-text-3);
      font-size: 12px;
      line-height: 1.5;
    }

    .detect-mono {
      font-size: 12px;
      font-family: 'JetBrains Mono', Consolas, monospace;
    }

    .detect-footer {
      display: flex;
      gap: 12px;
      align-items: center;
      justify-content: space-between;
      padding-top: 12px;
      border-top: 1px solid var(--color-border-2);
    }

    .detect-selected {
      color: var(--color-text-2);
      font-size: 12px;
    }

    :deep(.arco-table-th) {
      text-align: center;
      background-color: var(--color-fill-1);
    }
  }
</style>
