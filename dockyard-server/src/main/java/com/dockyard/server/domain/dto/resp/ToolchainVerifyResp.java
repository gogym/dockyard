package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Toolchain path verification result (does not throw; the failure reason is returned via
 * error so the frontend can show it inside the form)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolchainVerifyResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Whether this probe succeeded
     */
    private Boolean ok;

    /**
     * Version when the probe succeeded
     */
    private String version;

    /**
     * Failure reason (invalid path / missing directory / version probe failure etc.)
     */
    private String error;
}
