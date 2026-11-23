<template>
  <!-- 部署文件内容编辑弹窗：文件列表只展示路径，内容在此单独编辑 -->
  <a-modal
    v-model:visible="modalVisible"
    :title="fileModalTitle"
    :width="720"
    :mask-closable="false"
    @before-ok="onFileModalOk"
  >
    <a-form v-if="currentFile" :model="currentFile" layout="vertical">
      <a-form-item :label="t('serviceList.deployFilePath')" required :help="t('serviceList.deployFilePathHint')">
        <a-input v-model="currentFile.path" :max-length="255" placeholder="docker-compose.yml" />
      </a-form-item>
      <a-form-item :label="t('serviceList.deployFileContent')" required>
        <a-textarea
          v-model="currentFile.content"
          class="file-content-input"
          :auto-size="{ minRows: 16, maxRows: 24 }"
          placeholder="docker-compose.yml / .env 内容"
        />
      </a-form-item>
    </a-form>
  </a-modal>
  <input ref="fileImportInput" type="file" multiple class="hidden-file" @change="onImportDeployFiles" />
</template>

<script setup lang="ts">
  import { computed, ref } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import type { DeployFileDef } from '@/api/service';
  import { validateDeployFilePath } from '../composables/use-pipeline-steps';

  const { t } = useI18n();

  const props = defineProps<{
    /** 当前步骤的部署文件列表（与 config.files 同一数组引用，增删实时生效） */
    files: DeployFileDef[];
  }>();

  // -1 表示新增，其余为当前步骤 config.files 的下标
  const modalVisible = ref(false);
  const fileEditingIndex = ref(-1);
  const currentFile = ref<DeployFileDef | null>(null);
  const fileImportInput = ref<HTMLInputElement>();

  const fileModalTitle = computed(() => {
    const index = fileEditingIndex.value;
    const path = index >= 0 ? props.files[index]?.path : '';
    return path ? `${t('serviceList.deployFileEdit')}：${path}` : t('serviceList.deployFileAdd');
  });

  /** 打开内容编辑：idx=-1 新增，其余编辑对应下标 */
  const open = (idx: number) => {
    const source = props.files[idx];
    fileEditingIndex.value = idx;
    currentFile.value = source
      ? { path: source.path, content: source.content, mode: source.mode || '644' }
      : { path: '', content: '', mode: '644' };
    modalVisible.value = true;
  };

  /** 部署文件弹窗确认：校验路径与内容后写回当前步骤 */
  const onFileModalOk = () => {
    const file = currentFile.value;
    if (!file) {return true;}
    const error = validateDeployFilePath(file.path, props.files, t, fileEditingIndex.value);
    if (error) {
      Message.error(error);
      return false;
    }
    if (!file.content.trim()) {
      Message.error(t('serviceList.deployFileContentRequired'));
      return false;
    }
    const payload: DeployFileDef = {
      path: file.path.trim(),
      content: file.content,
      mode: file.mode || '644',
    };
    if (fileEditingIndex.value >= 0) {
      props.files.splice(fileEditingIndex.value, 1, payload);
    } else {
      props.files.push(payload);
    }
    return true;
  };

  const triggerImport = () => fileImportInput.value?.click();

  /** 本地文件导入：文件名作为部署目录内相对路径，.sh/.bash 默认 755 */
  const onImportDeployFiles = async (event: Event) => {
    const input = event.target as HTMLInputElement;
    const files = Array.from(input.files || []);
    input.value = '';
    if (!files.length) {return;}
    const target = props.files;
    let added = 0;
    for (const file of files) {
      const path = file.name;
      if (validateDeployFilePath(path, target, t)) {
        Message.warning(t('serviceList.deployFileImportSkipped', { path }));
        continue;
      }
      target.push({
        path,
        content: await file.text(),
        mode: /\.(sh|bash)$/i.test(path) ? '755' : '644',
      });
      added += 1;
    }
    if (added) {
      Message.success(t('serviceList.deployFileImported', { count: added }));
    }
  };

  defineExpose({ open, triggerImport });
</script>

<style scoped lang="less">
  .hidden-file {
    display: none;
  }

  // 部署文件内容编辑框（等宽字体，便于编辑 yml/脚本）
  .file-content-input {
    font-family: Consolas, Monaco, 'Courier New', monospace;
    font-size: 12px;
    line-height: 1.6;
  }
</style>
