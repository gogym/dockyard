<template>
  <a-modal
    :visible="true"
    :title="title"
    :width="440"
    :mask-closable="false"
    :ok-text="okText || t('layout.confirm')"
    :cancel-text="cancelText || t('layout.cancel')"
    :ok-button-props="{ disabled: !matched }"
    unmount-on-close
    @ok="emit('confirm')"
    @cancel="emit('cancel')"
    @close="emit('cancel')"
  >
    <div class="confirm-input">
      <div v-if="content" class="confirm-content">{{ content }}</div>
      <div v-if="keyword" class="confirm-hint">
        {{ t('components.confirmInput.keyword', { keyword }) }}
      </div>
      <a-input
        v-model="text"
        :placeholder="placeholder || t('components.confirmInput.placeholder')"
        allow-clear
        @press-enter="onPressEnter"
      />
    </div>
  </a-modal>
</template>

<script setup lang="ts">
  import { computed, ref } from 'vue';
  import i18n from '@/locale';

  // 说明：本组件由 confirmByInput 工具动态挂载到独立 app 实例，
  // 不能依赖宿主 app 的 i18n 安装，故直接使用全局 i18n 实例。
  const props = withDefaults(
    defineProps<{
      title: string;
      content?: string;
      /** 需要用户输入的确认文本；为空时无需输入即可确认 */
      keyword?: string;
      placeholder?: string;
      okText?: string;
      cancelText?: string;
    }>(),
    { content: '', keyword: '', placeholder: '', okText: '', cancelText: '' }
  );

  const emit = defineEmits<{ (e: 'confirm'): void; (e: 'cancel'): void }>();

  const t = i18n.global.t;
  const text = ref('');
  const matched = computed(() => !props.keyword || text.value.trim() === props.keyword);

  const onPressEnter = () => {
    if (matched.value) {emit('confirm');}
  };
</script>

<style scoped lang="less">
  .confirm-input {
    display: flex;
    flex-direction: column;
    gap: 10px;

    .confirm-content {
      font-size: 13px;
      line-height: 20px;
      color: var(--color-text-2);
    }

    .confirm-hint {
      font-size: 13px;
      color: rgb(var(--orange-6));

      code {
        padding: 1px 6px;
        font-family: 'JetBrains Mono', Consolas, monospace;
        font-weight: 600;
        color: rgb(var(--red-6));
        background: var(--color-fill-2);
        border-radius: 4px;
      }
    }
  }
</style>
