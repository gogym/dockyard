<template>
  <Teleport to="body">
    <div v-if="visible" class="slider-captcha">
      <div class="slider-captcha-mask" @click="handleClose"></div>
      <div class="slider-captcha-panel">
        <div class="slider-captcha-header">
          <div class="slider-captcha-heading">
            <span class="slider-captcha-badge">
              <svg
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
                <path d="M9 12l2 2 4-4" />
              </svg>
            </span>
            <span class="slider-captcha-title">安全验证</span>
          </div>
          <span class="slider-captcha-close" @click="handleClose">
            <icon-close />
          </span>
        </div>

        <div class="slider-captcha-body">
          <div class="slider-stage" :style="{ width: imageWidth + 'px' }">
            <img class="stage-bg" :src="bgImage" :width="imageWidth" :height="imageHeight" draggable="false" />
            <img
              v-if="sliderImage"
              class="stage-piece"
              :src="sliderImage"
              draggable="false"
              :style="{
                top: sliderY + 'px',
                left: currentX + 'px',
                width: sliderSize + 'px',
                height: sliderSize + 'px',
              }"
            />
            <div v-if="loading" class="stage-loading">
              <a-spin />
            </div>

            <!-- 拖动轨道：成功绿色打勾 / 失败红色提示后自动换图 -->
            <div
              class="stage-track"
              :class="{ verified: verifyPassed, failed: verifyFailed, dragging: isDragging }"
              @mousedown.prevent="startDrag"
              @touchstart.prevent="startDrag"
            >
              <div class="track-fill" :style="{ width: fillWidth + 'px' }"></div>

              <div v-if="verifyPassed" class="track-state state-ok">
                <svg class="state-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 13l4 4L19 7" /></svg>
                <span>验证成功</span>
              </div>
              <div v-else-if="verifyFailed" class="track-state state-fail">
                <svg class="state-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 18L18 6M6 6l12 12" /></svg>
                <span>验证失败，请重试</span>
              </div>
              <template v-else>
                <div class="track-handle" :style="{ left: handleX + 'px' }">
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M8 7h12m0 0l-4-4m4 4l-4 4m0 6H4m0 0l4 4m-4-4l4-4" /></svg>
                </div>
                <span class="track-text">{{ isDragging ? '松开完成验证' : '向右拖动滑块完成验证' }}</span>
              </template>
            </div>
          </div>

          <div class="slider-captcha-actions">
            <span class="slider-captcha-refresh" @click="refresh">刷新验证码</span>
          </div>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<script lang="ts" setup>
  import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue';
  import { getSliderCaptcha, verifySliderCaptcha } from '@/api/captcha';

  const props = defineProps<{
    visible: boolean;
  }>();

  const emit = defineEmits<{
    (e: 'success', captchaId: string, captchaX: number): void;
    (e: 'close'): void;
  }>();

  // 轨道内把手尺寸（把手在轨道内按比例滑动，与拼图位移解耦）
  const HANDLE_WIDTH = 40;

  const loading = ref(false);
  const bgImage = ref('');
  const sliderImage = ref('');
  const imageWidth = ref(310);
  const imageHeight = ref(155);
  const sliderSize = ref(50); // 拼图边长，由后端 sliderWidth 决定，保证与缺口一致
  const sliderY = ref(0);
  const currentX = ref(0); // 拼图横向位移（0 ~ maxOffset）
  const isDragging = ref(false);
  const startX = ref(0);
  const captchaId = ref('');
  const verifyPassed = ref(false);
  const verifyFailed = ref(false);
  let failTimer: ReturnType<typeof setTimeout> | undefined;

  // 拼图最大位移：图片可移动范围
  const maxOffset = computed(() => Math.max(0, imageWidth.value - sliderSize.value));
  // 把手在轨道内的行程
  const handleTravel = computed(() => Math.max(0, imageWidth.value - HANDLE_WIDTH - 8));
  // 拼图位移映射到把手位置（等比）
  const handleX = computed(() =>
    maxOffset.value ? (currentX.value / maxOffset.value) * handleTravel.value + 4 : 4
  );
  // 轨道进度填充宽度（验证通过铺满）
  const fillWidth = computed(() =>
    verifyPassed.value ? imageWidth.value : handleX.value + HANDLE_WIDTH
  );

  async function loadCaptcha() {
    loading.value = true;
    verifyPassed.value = false;
    verifyFailed.value = false;
    currentX.value = 0;
    try {
      const res = await getSliderCaptcha();
      captchaId.value = res.data.captchaId;
      bgImage.value = res.data.backgroundImage;
      sliderImage.value = res.data.sliderImage;
      imageWidth.value = res.data.imageWidth;
      imageHeight.value = res.data.imageHeight;
      sliderY.value = res.data.sliderY;
      sliderSize.value = res.data.sliderWidth || sliderSize.value;
    } catch (err) {
      console.error('获取验证码失败', err);
    } finally {
      loading.value = false;
    }
  }

  function refresh() {
    loadCaptcha();
  }

  function clamp(x: number) {
    return Math.max(0, Math.min(maxOffset.value, x));
  }

  function onDrag(e: MouseEvent | TouchEvent) {
    if (!isDragging.value) {return;}
    const clientX = (e as MouseEvent).clientX || (e as TouchEvent).touches[0].clientX;
    currentX.value = clamp(clientX - startX.value);
  }

  async function endDrag() {
    if (!isDragging.value) {return;}
    isDragging.value = false;
    document.removeEventListener('mousemove', onDrag);
    document.removeEventListener('mouseup', endDrag);
    document.removeEventListener('touchmove', onDrag);
    document.removeEventListener('touchend', endDrag);

    if (currentX.value < 5) {return;}

    try {
      const res = await verifySliderCaptcha({
        captchaId: captchaId.value,
        x: Math.round(currentX.value),
        y: sliderY.value,
      });
      if (res.data) {
        verifyPassed.value = true;
        setTimeout(() => {
          emit('success', captchaId.value, Math.round(currentX.value));
        }, 500);
      } else {
        // 短暂红色失败提示后自动换一张新图
        verifyFailed.value = true;
        failTimer = setTimeout(() => {
          verifyFailed.value = false;
          loadCaptcha();
        }, 1000);
      }
    } catch (err) {
      verifyFailed.value = true;
      failTimer = setTimeout(() => {
        verifyFailed.value = false;
        loadCaptcha();
      }, 1000);
    }
  }

  function startDrag(e: MouseEvent | TouchEvent) {
    if (verifyPassed.value || verifyFailed.value || loading.value) {return;}
    isDragging.value = true;
    startX.value =
      ((e as MouseEvent).clientX || (e as TouchEvent).touches[0].clientX) - currentX.value;
    document.addEventListener('mousemove', onDrag);
    document.addEventListener('mouseup', endDrag);
    document.addEventListener('touchmove', onDrag);
    document.addEventListener('touchend', endDrag);
  }

  function handleClose() {
    emit('close');
  }

  // 监听 visible 变化，显示时自动加载验证码
  watch(
    () => props.visible,
    (val) => {
      if (val) {
        loadCaptcha();
      }
    }
  );

  onMounted(() => {
    if (props.visible) {
      loadCaptcha();
    }
  });

  onBeforeUnmount(() => {
    if (failTimer) {clearTimeout(failTimer);}
    document.removeEventListener('mousemove', onDrag);
    document.removeEventListener('mouseup', endDrag);
    document.removeEventListener('touchmove', onDrag);
    document.removeEventListener('touchend', endDrag);
  });
</script>

<style lang="less" scoped>
  .slider-captcha {
    &-mask {
      position: fixed;
      inset: 0;
      z-index: 1000;
      background: rgba(15, 23, 42, 0.45);
      backdrop-filter: blur(4px);
      animation: mask-in 0.2s ease;
    }

    &-panel {
      position: fixed;
      top: 50%;
      left: 50%;
      z-index: 1001;
      max-width: calc(100vw - 24px);
      overflow: hidden;
      background: var(--color-bg-2);
      border: 1px solid var(--color-border-2);
      border-radius: 16px;
      box-shadow:
        0 30px 70px -18px rgba(2, 6, 23, 0.55),
        0 0 0 1px rgba(255, 255, 255, 0.04) inset;
      transform: translate(-50%, -50%);
      animation: panel-in 0.26s cubic-bezier(0.22, 1, 0.36, 1);
    }

    &-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 14px 18px;
      border-bottom: 1px solid var(--color-border-2);
    }

    &-heading {
      display: flex;
      align-items: center;
      gap: 10px;
    }

    &-badge {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 26px;
      height: 26px;
      color: #fff;
      background: linear-gradient(135deg, #4f46e5 0%, #06b6d4 100%);
      border-radius: 8px;

      svg {
        width: 16px;
        height: 16px;
      }
    }

    &-title {
      color: var(--color-text-1);
      font-weight: 600;
      font-size: 15px;
    }

    &-close {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 26px;
      height: 26px;
      color: var(--color-text-3);
      font-size: 15px;
      border-radius: 6px;
      cursor: pointer;
      transition: background 0.2s, color 0.2s;

      &:hover {
        color: var(--color-text-1);
        background: var(--color-fill-2);
      }
    }

    &-body {
      padding: 18px;
      overflow-x: auto;
    }

    &-actions {
      display: flex;
      justify-content: flex-end;
      margin-top: 12px;
    }

    &-refresh {
      color: rgb(var(--primary-6));
      font-size: 13px;
      cursor: pointer;
      transition: opacity 0.2s;

      &:hover {
        opacity: 0.75;
      }
    }
  }

  // 图片 + 轨道一体化容器
  .slider-stage {
    position: relative;
    overflow: hidden;
    background: var(--color-fill-2);
    border: 1px solid var(--color-border-2);
    border-radius: 12px;
  }

  .stage-bg {
    display: block;
    user-select: none;
  }

  .stage-piece {
    position: absolute;
    z-index: 2;
    filter: drop-shadow(0 2px 6px rgba(0, 0, 0, 0.35));
    will-change: left;
  }

  .stage-loading {
    position: absolute;
    top: 0;
    left: 0;
    right: 0;
    bottom: 46px;
    display: flex;
    align-items: center;
    justify-content: center;
    background: rgba(0, 0, 0, 0.04);
  }

  // 拖动轨道
  .stage-track {
    position: relative;
    height: 46px;
    overflow: hidden;
    background: var(--color-fill-3);
    border-top: 1px solid var(--color-border-2);
    transition: background 0.25s;

    &.verified {
      background: rgba(0, 180, 42, 0.14);
    }

    &.failed {
      background: rgba(245, 63, 63, 0.12);
    }

    &.dragging {
      cursor: grabbing;
    }
  }

  .track-fill {
    position: absolute;
    top: 0;
    bottom: 0;
    left: 0;
    z-index: 0;
    background: linear-gradient(135deg, #4f46e5 0%, #06b6d4 100%);
    opacity: 0.16;
    transition: width 0.06s linear;
  }

  .track-handle {
    position: absolute;
    top: 50%;
    z-index: 3;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 40px;
    height: 34px;
    color: #fff;
    background: linear-gradient(135deg, #4f46e5 0%, #06b6d4 100%);
    border-radius: 9px;
    box-shadow: 0 6px 16px -4px rgba(79, 70, 229, 0.7);
    cursor: grab;
    transform: translateY(-50%);

    svg {
      width: 18px;
      height: 18px;
    }

    &:active {
      cursor: grabbing;
    }
  }

  .track-text {
    position: absolute;
    inset: 0;
    z-index: 1;
    display: flex;
    align-items: center;
    justify-content: center;
    color: var(--color-text-3);
    font-size: 13px;
    pointer-events: none;
  }

  .track-state {
    position: absolute;
    inset: 0;
    z-index: 2;
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    font-weight: 500;
    font-size: 13px;

    .state-icon {
      width: 16px;
      height: 16px;
    }

    &.state-ok {
      color: #00b42a;
    }

    &.state-fail {
      color: #f53f3f;
    }
  }

  @keyframes mask-in {
    from {
      opacity: 0;
    }
    to {
      opacity: 1;
    }
  }

  @keyframes panel-in {
    from {
      opacity: 0;
      transform: translate(-50%, -46%) scale(0.96);
    }
    to {
      opacity: 1;
      transform: translate(-50%, -50%) scale(1);
    }
  }
</style>
