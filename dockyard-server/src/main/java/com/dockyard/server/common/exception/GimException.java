package com.dockyard.server.common.exception;

import com.dockyard.server.common.result.ResultCode;
import lombok.Getter;

/**
 * Unified business exception base class. Business errors surface as HTTP 200 +
 * a non-200 {@code Result.code}; HTTP-level statuses are reserved for
 * authentication/authorization failures (see JenkinsApiExceptionHandler).
 */
@Getter
public class GimException extends RuntimeException {

    private final String code;

    public GimException(String code, String message) {
        super(message);
        this.code = code;
    }

    public GimException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }

    public GimException(String message) {
        super(message);
        this.code = ResultCode.FAIL.getCode();
    }
}
