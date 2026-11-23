package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Build machine disk cleanup request.
 * <p>
 * Empty serverId means the platform local machine; dryRun=true is a read-only scan (returns
 * the reclaimable image list) without deletion; dryRun=false performs cleanup: imageIds holds
 * the image IDs checked by the frontend to delete, while cleanCache/pruneUnused control
 * build-cache cleanup and one-click cleanup of all unused images respectively.
 */
@Data
public class DiskCleanupReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID (empty = platform local machine).
     */
    private Long serverId;

    /**
     * Whether to only scan and preview: true returns the image list read-only without
     * deleting; false/empty performs the actual cleanup.
     */
    private Boolean dryRun;

    /**
     * Image IDs to delete (effective when dryRun=false, executed one docker rmi at a time).
     */
    private List<String> imageIds;

    /**
     * Whether to also clean the build cache (docker builder prune -f).
     */
    private Boolean cleanCache;

    /**
     * Whether to one-click clean all unused images (docker image prune -af).
     */
    private Boolean pruneUnused;
}
