/**
 * 新手引导（driver.js 封装）
 * - 完成态存 localStorage（dy-tour-done-<key>），首次进入自动播放一次
 * - 重放入口传 force=true 无视完成态
 * - 自动过滤定位不到元素的步骤，避免 driver.js 对空元素报错
 */
import { driver, type Config } from 'driver.js';
import 'driver.js/dist/driver.css';

const TOUR_DONE_PREFIX = 'dy-tour-done-';

export type TourStep = NonNullable<Config['steps']>[number];

export interface TourBtnText {
  next: string;
  prev: string;
  done: string;
}

const isTourDone = (key: string): boolean =>
  localStorage.getItem(TOUR_DONE_PREFIX + key) === '1';

const markTourDone = (key: string): void => {
  try {
    localStorage.setItem(TOUR_DONE_PREFIX + key, '1');
  } catch {
    // 隐私模式等 localStorage 不可用时静默忽略
  }
};

/** 启动引导；force=true 时无视完成态强制播放（用于"重新查看"入口） */
export const startTour = (
  key: string,
  steps: TourStep[],
  btnText: TourBtnText,
  force = false
): void => {
  if (!force && isTourDone(key)) {
    return;
  }
  const valid = steps.filter(
    (step) => !step.element || document.querySelector(step.element as string)
  );
  if (!valid.length) {
    return;
  }
  markTourDone(key);
  const instance = driver({
    allowClose: true,
    nextBtnText: btnText.next,
    prevBtnText: btnText.prev,
    doneBtnText: btnText.done,
    steps: valid,
  });
  instance.drive();
};
