package com.dockyard.server.common.exception;

import com.dockyard.server.common.result.ResultCode;

/** Authorization failure (insufficient permission) */
public class AuthorizationException extends GimException {

    public AuthorizationException(String code, String message) {
        super(code, message);
    }

    public AuthorizationException(ResultCode resultCode) {
        super(resultCode.getCode(), resultCode.getMsg());
    }

    public AuthorizationException(ResultCode resultCode, String message) {
        super(resultCode, message);
    }
}
