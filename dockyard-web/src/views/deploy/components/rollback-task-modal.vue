<template>
  <a-modal
    v-model:visible="visible"
    :title="t('deployList.rollbackTitle')"
    :width="460"
    :mask-closable="false"
    unmount-on-close
    @before-ok="onSubmit"
  >
    <a-alert type="warning" :style="{ marginBottom: '16px' }">
      {{ t('deployList.rollbackAlert', { service: task?.serviceName || '' }) }}
    </a-alert>
    <a-form :model="form" layout="vertical">
      <a-form-item
        field="deployTag"
        :label="t('deployList.rollbackTag')"
        :help="t('deployList.rollbackTagHint')"
      >
        <a-select
          v-model="form.deployTag"
          :placeholder="t('deployList.rollbackTagPlaceholder')"
          allow-create
          allow-clear
          :loading="tagsLoading"
        >
          <a-option v-for="tag in historyTags" :key="tag" :value="tag">{{
            tag
          }}</a-option>
        </a-select>
      </a-form-item>
    </a-form>
  </a-modal>
</template>

<script setup lang="ts">
  /**
   * 回滚弹窗：历史成功版本下拉来自镜像标签列表，留空则由后端取上一个成功版本。
   * 打开时拉取标签，失败静默（下拉仍可手输）
   */
  import { ref, reactive, computed, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import {
    fetchHistoryTags,
    rollbackDeploy,
    type TaskItem,
  } from '@/api/deploy';

  const props = defineProps<{
    visible: boolean;
    task: TaskItem | null;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'rolled-back'): void;
  }>();

  const { t } = useI18n();
  const tagsLoading = ref(false);
  const historyTags = ref<string[]>([]);
  const form = reactive({ deployTag: '' });

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  watch(
    () => props.visible,
    async (shown) => {
      if (!shown || !props.task) {
        return;
      }
      form.deployTag = '';
      historyTags.value = [];
      tagsLoading.value = true;
      try {
        const res = await fetchHistoryTags(
          props.task.serverId,
          props.task.serviceId
        );
        historyTags.value = res.data || [];
      } catch {
        historyTags.value = [];
      } finally {
        tagsLoading.value = false;
      }
    }
  );

  /** before-ok 返回 false 时弹窗保持打开，失败可改标签重试 */
  const onSubmit = async (): Promise<boolean> => {
    const task = props.task;
    if (!task) {
      return false;
    }
    try {
      await rollbackDeploy(
        task.serverId,
        task.serviceId,
        form.deployTag || undefined
      );
      Message.success(t('deployList.rollbackSuccess'));
      emit('rolled-back');
      return true;
    } catch {
      return false;
    }
  };
</script>
