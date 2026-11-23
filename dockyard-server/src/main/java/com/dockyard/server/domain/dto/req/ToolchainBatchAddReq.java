package com.dockyard.server.domain.dto.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Toolchain batch adoption request (checked probe results written in one shot).
 */
@Data
public class ToolchainBatchAddReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Build machine server ID (empty = platform local machine).
     */
    private Long serverId;

    /**
     * Probe results to adopt.
     */
    @Valid
    @NotEmpty(message = "Select at least one probe result")
    private List<Item> items;

    /**
     * A single item to adopt.
     */
    @Data
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * Type: jdk / maven / node / gradle.
         */
        private String type;

        /**
         * Installation home directory.
         */
        private String homePath;

        /**
         * Detected version (the server's re-probe at save time is authoritative).
         */
        private String version;
    }
}
