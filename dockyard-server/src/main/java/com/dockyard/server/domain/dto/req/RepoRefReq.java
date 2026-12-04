package com.dockyard.server.domain.dto.req;

import lombok.Data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.Serializable;

/**
 * Repo reference request: branch/tag lists and commit history queries.
 */
@Data
public class RepoRefReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Service must not be empty")
    private Long serviceId;

    /**
     * Branch or tag name (empty = the service's default branch).
     */
    @Size(max = 200, message = "Branch/tag is too long")
    private String ref;

    /**
     * Commit history row limit.
     */
    @Min(value = 1, message = "Invalid limit")
    @Max(value = 500, message = "Limit must be at most 500")
    private Integer limit = 100;

    /**
     * Branch/tag list only: skip the short cache and ask the remote again.
     */
    private Boolean force;
}
