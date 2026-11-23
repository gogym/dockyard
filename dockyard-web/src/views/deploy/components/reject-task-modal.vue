<template>
  <a-modal
    v-model:visible="visible"
    :title="t('deployList.rejectTitle')"
    :width="460"
    :mask-closable="false"
    unmount-on-close
    @before-ok="onSubmit"
  >
    <a-form :model="form" layout="vertical">
      <a-form-item field="reason" :label="t('deployList.rejectReason')">
        <a-input v-model="form.reason" :max-length="200" allow-clear />
      </a-form-item>
    </a-form>
  </a-modal>
</template>

<script setup lang="ts">
  /**
   * 驳回待审批任务弹窗：只收集理由，审批动作由父列表在成功后刷新
   * before-ok 返回 false 时 arco 保持弹窗打开，便于失败后改理由重试
   */
  import { ref, reactive, computed, watch } from 'vue';
  import { useI18n } from 'vue-i18n';
  import { Message } from '@arco-design/web-vue';
  import { rejectTask, type TaskItem } from '@/api/deploy';

  const props = defineProps<{
    visible: boolean;
    task: TaskItem | null;
  }>();

  const emit = defineEmits<{
    (e: 'update:visible', value: boolean): void;
    (e: 'rejected'): void;
  }>();

  const { t } = useI18n();
  const submitting = ref(false);
  const form = reactive({ reason: '' });

  const visible = computed({
    get: () => props.visible,
    set: (value: boolean) => emit('update:visible', value),
  });

  /** 每次打开清空上次的理由，避免把驳回 A 的说明带进 B */
  watch(
    () => props.visible,
    (shown) => {
      if (shown) {
        form.reason = '';
      }
    }
  );

  const onSubmit = async (): Promise<boolean> => {
    if (!props.task || submitting.value) {
      return false;
    }
    submitting.value = true;
    try {
      await rejectTask(props.task.id, form.reason || undefined);
      Message.success(t('deployList.rejectSuccess'));
      emit('rejected');
      return true;
    } catch {
      return false;
    } finally {
      submitting.value = false;
    }
  };
</script>
