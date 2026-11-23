package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Build toolchain entity (local JDK/Maven/Node/Gradle environments on the deploy host)
 */
@Data
@TableName("t_deploy_toolchain")
public class DeployToolchain implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Toolchain name (unique)
     */
    private String name;

    /**
     * Type: jdk / maven / node / gradle
     */
    private String type;

    /**
     * Owning build machine server ID (null = platform local machine; a toolchain path maps to one machine)
     */
    private Long serverId;

    /**
     * Install home directory (e.g. /opt/jdk-21)
     */
    private String homePath;

    /**
     * Version (auto-detected by running -version on save)
     */
    private String version;

    /**
     * Last version probe time (backfilled on save/re-probe; also updated when the probe fails)
     */
    private LocalDateTime lastProbedAt;

    /**
     * Whether the last probe succeeded (null-never probed; the failure state is persisted
     * so it remains visible after list refresh)
     */
    private Boolean lastProbeOk;

    /**
     * Last probe failure reason (cleared on success)
     */
    private String lastProbeError;

    /**
     * Remark
     */
    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
