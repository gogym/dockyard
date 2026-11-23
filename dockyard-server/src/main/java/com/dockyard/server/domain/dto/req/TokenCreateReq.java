package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * API Token creation request.
 */
@Data
public class TokenCreateReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Token name (usage description).
     */
    @NotBlank(message = "Token name must not be empty")
    @Size(max = 64, message = "Token name must be at most 64 characters")
    private String name;

    /**
     * Granted scope (comma-separated permission points; empty = login identity only).
     * <p>
     * The cap must fit the full permission catalog: 41 permission points joined by commas
     * total 525 characters — a 512 cap would make an all-permissions Token impossible to
     * issue.
     */
    @Size(max = 1024, message = "Scope must be at most 1024 characters")
    private String scope;

    /**
     * Valid days (empty = server default 90 days; the server no longer issues never-expiring
     * tokens).
     */
    @Min(value = 1, message = "Valid days must be at least 1")
    @Max(value = 365, message = "Valid days must be at most 365")
    private Integer expiresDays;
}
