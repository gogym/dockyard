package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Admin console login request (fields align with the frontend LoginData).
 */
@Data
public class LoginReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "Account cannot be empty")
    @Size(max = 64, message = "Account must be at most 64 characters")
    private String account;

    @NotBlank(message = "Password must not be empty")
    @Size(max = 128, message = "Password must be at most 128 characters")
    private String password;

    /**
     * Slider captcha ID (must pass /captcha/slider/verify before login).
     */
    private String captchaId;

    /**
     * Slider captcha X coordinate (for logging only).
     */
    private Integer captchaX;
}
