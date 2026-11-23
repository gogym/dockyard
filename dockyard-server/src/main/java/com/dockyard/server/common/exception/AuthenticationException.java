package com.dockyard.server.common.exception;

import com.dockyard.server.common.result.ResultCode;

/** Authentication failure (login or token validation) */
public class AuthenticationException extends GimException {

    public AuthenticationException(String code, String message) {
        super(code, message);
    }

    public AuthenticationException(ResultCode resultCode, String message) {
        super(resultCode.getCode(), message);
    }

    public AuthenticationException(ResultCode resultCode) {
        super(resultCode.getCode(), resultCode.getMsg());
    }
}
