package com.dockyard.server.common.result;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Unified response codes. HTTP status stays 200 for business errors; the frontend
 * branches on {@code code} (see JenkinsApiExceptionHandler for the rationale).
 */
@AllArgsConstructor
@Getter
public enum ResultCode {

    SUCCESS("200", "Success"),
    FAIL("500", "Operation failed"),
    TOKEN_INVALID("401", "Invalid token"),

    // User-related (4001-4099)
    USER_NOT_FOUND("4001", "User not found"),
    INVALID_CREDENTIALS("4002", "Invalid account or password"),
    USER_DISABLED("4003", "User has been disabled"),
    DUPLICATE_ACCOUNT("4004", "Account already exists"),
    INVALID_CAPTCHA("4005", "Captcha verification failed"),
    IDENTITY_DENIED("4006", "Login not allowed for this client type"),
    LOGIN_SECURITY_CHECK("4008", "Additional login verification required"),

    // Role/permission-related (4200-4299)
    ROLE_NOT_FOUND("4201", "Role not found"),
    DUPLICATE_ROLE_CODE("4202", "Role code already exists"),
    UNAUTHORIZED("4203", "Permission denied");

    private final String code;
    private final String msg;
}
