package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Base environment one-click install status (installation runs asynchronously in the
 * background; the frontend polls this status).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BaseEnvStatusResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Tool key: git / gitbash.
     */
    private String key;

    /**
     * Status: idle-not started / running-installing / success-completed / failed-failed.
     */
    private String status;

    /**
     * Extra info (command in progress, failure reason, output tail, etc.).
     */
    private String message;
}
