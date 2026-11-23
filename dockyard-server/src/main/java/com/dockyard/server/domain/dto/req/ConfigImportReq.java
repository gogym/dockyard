package com.dockyard.server.domain.dto.req;

import com.dockyard.server.domain.dto.resp.ConfigBundle;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Configuration import request.
 */
@Data
public class ConfigImportReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * The data bundle to import.
     */
    @NotNull(message = "Import bundle must not be empty")
    private ConfigBundle bundle;

    /**
     * Conflict strategy: skip (skip same names, default) / overwrite (overwrite same names).
     */
    private String conflictStrategy = "skip";

    /**
     * Dry run: only counts the creates/overwrites/skips that would happen, without persisting.
     */
    private Boolean dryRun = false;
}
