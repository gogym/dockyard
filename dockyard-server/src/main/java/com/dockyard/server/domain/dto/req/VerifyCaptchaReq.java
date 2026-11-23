package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;

/**
 * Slider captcha verification request.
 */
@Data
public class VerifyCaptchaReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "Captcha ID must not be empty")
    private String captchaId;

    @Min(value = 0, message = "Invalid X coordinate")
    @Max(value = 10000, message = "Invalid X coordinate")
    private int x;
}
