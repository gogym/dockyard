package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Config import result (shared by dry-run and actual import)
 */
@Data
public class ConfigImportResult implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Whether this is a dry run (nothing persisted)
     */
    private boolean dryRun;

    private EntityStat servers = new EntityStat();
    private EntityStat services = new EntityStat();
    private EntityStat toolchains = new EntityStat();
    private EntityStat credentials = new EntityStat();

    /**
     * Hint messages (skipped sensitive fields, invalid nodes, secrets to re-enter, etc.)
     */
    private List<String> warnings = new ArrayList<>();

    /**
     * Per-item failure details: items failing validation are rejected (the rest import as
     * usual); here are the reasons that can be relayed to the operator
     */
    private List<String> errors = new ArrayList<>();

    /**
     * Processing stats for one entity kind
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EntityStat implements Serializable {
        private static final long serialVersionUID = 1L;
        private int created;
        private int updated;
        private int skipped;
        /**
         * Count rejected for failing validation (not counted in created/updated/skipped)
         */
        private int failed;
    }
}
