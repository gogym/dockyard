package com.dockyard.server.domain.dto.base;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Slider captcha response returned by {@code GET /api/auth/captcha/slider}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SliderCaptchaResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Unique captcha id used for later verification */
    private String captchaId;

    /** Background image (Base64 PNG) */
    private String backgroundImage;

    /** Slider image (Base64 PNG) */
    private String sliderImage;

    /** Image width */
    private Integer imageWidth;

    /** Image height */
    private Integer imageHeight;

    /** Slider width (square edge length) */
    private Integer sliderWidth;

    /** Slider Y coordinate (the frontend positions the slider vertically with it) */
    private Integer sliderY;
}
