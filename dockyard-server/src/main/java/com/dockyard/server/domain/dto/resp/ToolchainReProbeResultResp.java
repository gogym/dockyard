package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Toolchain batch re-probe result (single item)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolchainReProbeResultResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Toolchain ID
     */
    private Long id;

    private String name;

    /**
     * Whether this probe succeeded; on failure version keeps the old value and error gives
     * the reason (the tool may have been moved/uninstalled, builds will fail and need manual care)
     */
    private Boolean ok;

    /**
     * New version when the probe succeeded
     */
    private String version;

    /**
     * Failure reason
     */
    private String error;
}
