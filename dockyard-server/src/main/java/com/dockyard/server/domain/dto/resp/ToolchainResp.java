package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Build toolchain response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolchainResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String name;

    /**
     * Type: jdk / maven / node / gradle
     */
    private String type;

    /**
     * Owning build machine server ID (null means the platform local machine)
     */
    private Long serverId;

    /**
     * Owning machine name (empty for the platform local machine, backfilled by the service layer)
     */
    private String serverName;

    private String homePath;

    /**
     * Version (auto-detected on save)
     */
    private String version;

    /**
     * Last version probe time (use it to judge whether the version snapshot is stale after a tool upgrade)
     */
    private String lastProbedAt;

    /**
     * Whether the last probe succeeded (null-never probed)
     */
    private Boolean lastProbeOk;

    /**
     * Last probe failure reason (null on success)
     */
    private String lastProbeError;

    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    private String createdAt;

    private String updatedAt;
}
