package com.dockyard.server.domain.dto.req;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.Serializable;

/**
 * Single commit detail request: commit info + changes.
 */
@Data
public class RepoCommitReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Service must not be empty")
    private Long serviceId;

    @NotBlank(message = "Commit must not be empty")
    @Size(max = 200, message = "Commit reference is too long")
    private String sha;
}
