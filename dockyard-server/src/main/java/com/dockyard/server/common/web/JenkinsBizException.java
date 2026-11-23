package com.dockyard.server.common.web;

import com.dockyard.server.common.exception.GimException;
import lombok.Getter;

/**
 * DockYard business exception: the unified carrier for "expected business failures" raised
 * by service layers.
 * <p>
 * Extends {@link GimException}, the shared base of this service, so even when caught by a
 * generic fallback handler the response stays HTTP 200 + business code instead of a raw 500.
 * This service's {@link JenkinsApiExceptionHandler} handles it first and attaches the data
 * payload.
 * <p>
 * Coding rule: new service-layer code must not use IllegalArgumentException /
 * IllegalStateException for business errors; throw this exception with a
 * {@link JenkinsErrorCode} instead.
 */
@Getter
public class JenkinsBizException extends GimException {

    private final JenkinsErrorCode errorCode;

    /** Optional structured payload (e.g. field-level error list), placed into the response data */
    private final Object data;

    public JenkinsBizException(JenkinsErrorCode errorCode) {
        super(errorCode.getCode(), errorCode.getMsg());
        this.errorCode = errorCode;
        this.data = null;
    }

    public JenkinsBizException(JenkinsErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
        this.errorCode = errorCode;
        this.data = null;
    }

    public JenkinsBizException(JenkinsErrorCode errorCode, String message, Object data) {
        super(errorCode.getCode(), message);
        this.errorCode = errorCode;
        this.data = data;
    }
}
