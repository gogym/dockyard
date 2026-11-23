package com.dockyard.server.common.exception;

import com.dockyard.server.common.result.ResultCode;

/** Requested resource does not exist */
public class ResourceNotFoundException extends GimException {

    public ResourceNotFoundException(String code, String message) {
        super(code, message);
    }

    public ResourceNotFoundException(ResultCode resultCode) {
        super(resultCode.getCode(), resultCode.getMsg());
    }

    public ResourceNotFoundException(ResultCode resultCode, String message) {
        super(resultCode, message);
    }

    public ResourceNotFoundException(String resourceType, Long id) {
        super("404", resourceType + " not found, ID: " + id);
    }
}
