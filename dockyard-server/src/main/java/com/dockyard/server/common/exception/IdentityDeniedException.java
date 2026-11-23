package com.dockyard.server.common.exception;

import com.dockyard.server.common.result.ResultCode;

/** Identity denied - the account may not log in from this client type */
public class IdentityDeniedException extends GimException {

    public IdentityDeniedException(ResultCode resultCode) {
        super(resultCode.getCode(), resultCode.getMsg());
    }

    public IdentityDeniedException(String message) {
        super(message);
    }
}
