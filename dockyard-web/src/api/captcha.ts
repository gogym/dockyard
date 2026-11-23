import { http } from '@/utils/http';

/**
 * 获取滑块验证码响应数据
 */
interface SliderCaptchaResp {
  captchaId: string; // 验证码唯一标识
  backgroundImage: string; // 背景图 Base64 编码（含 data URI 前缀）
  sliderImage: string; // 滑块图 Base64 编码（含 data URI 前缀）
  imageWidth: number; // 背景图宽度（像素）
  imageHeight: number; // 背景图高度（像素）
  sliderWidth: number; // 滑块宽度（滑块图为正方形，宽即边长）
  sliderY: number; // 滑块Y坐标，前端需在此垂直位置渲染滑块
}

/**
 * 校验滑块验证码请求参数
 */
interface VerifyCaptchaData {
  captchaId: string; // 验证码ID
  x: number; // 用户拖动的X坐标
  y: number; // 用户拖动的Y坐标
}

/**
 * 获取滑块验证码
 * 返回背景图和滑块图的Base64编码数据
 */
export function getSliderCaptcha() {
  return http.get<SliderCaptchaResp>('/auth/captcha/slider');
}

/**
 * 校验滑块验证码
 * @param data - 验证码校验数据
 */
export function verifySliderCaptcha(data: VerifyCaptchaData) {
  return http.post<boolean>('/auth/captcha/slider/verify', data);
}
