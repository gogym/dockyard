package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Deploy task creation request (multi-service batch supported).
 */
@Data
public class DeployTaskCreateReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Target server must not be empty")
    private Long serverId;

    @NotEmpty(message = "Service list must not be empty")
    private List<Long> serviceIds;

    /**
     * Action: update (deploy update), restart, stop, start.
     */
    @Pattern(regexp = "^(update|restart|stop|start)$", message = "Action supports only update, restart, stop, start")
    private String action = "update";

    /**
     * Image version tag; empty = use the service default tag (effective only for update).
     */
    @Size(max = 64, message = "Version tag must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "Version tag allows only letters, digits, dot, underscore, hyphen")
    private String deployTag;

    /**
     * Branch/tag override (when non-empty replaces the git_checkout step's branch; for
     * repo-managed linked deploys).
     */
    @Size(max = 128, message = "Branch/tag must be at most 128 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "Branch/tag allows only letters, digits, dot, underscore, hyphen")
    private String branch;

    /**
     * Spring profile; empty = keep the server's .env config.
     */
    @Size(max = 32, message = "profile must be at most 32 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "profile allows only letters, digits, dot, underscore, hyphen")
    private String profile;

    /**
     * JVM options (e.g. -Xms1g -Xmx2g).
     * <p>
     * The character set matches the runtime CommandValidator's JVM options whitelist, so
     * invalid input is rejected at submit time instead of failing mid-deploy.
     */
    @Size(max = 512, message = "JVM options must be at most 512 characters")
    @Pattern(regexp = "^[A-Za-z0-9 \\t\\-.=,:_+]*$", message = "JVM options allow only letters, digits, spaces and symbols like -.=:,_+")
    private String jvmOpts;

    @Min(value = 1, message = "Invalid page number")
    private Integer pageNum = 1;

    @Min(value = 1, message = "Invalid page size")
    @Max(value = 100, message = "Page size must be at most 100")
    private Integer pageSize = 10;
}
