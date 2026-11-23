package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Toolchain auto-detection result (one discovered install environment on a machine)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolchainDetectResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Type: jdk / maven / node / gradle
     */
    private String type;

    /**
     * Install home directory (can be saved directly as the toolchain path)
     */
    private String homePath;

    /**
     * Version (obtained by running -version; empty when detection fails)
     */
    private String version;

    /**
     * Discovery source: env-environment variable / path-PATH / scan-common install directories
     */
    private String source;

    /**
     * Source detail (e.g. JAVA_HOME, /usr/lib/jvm)
     */
    private String sourceDetail;

    /**
     * Whether this path is already managed as a toolchain
     */
    private Boolean registered;

    /**
     * Corresponding toolchain ID when already managed
     */
    private Long toolchainId;
}
