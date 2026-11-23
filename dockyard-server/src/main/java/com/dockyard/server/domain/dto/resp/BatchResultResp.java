package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Batch operation result: validates each item's state, counts successes/skips, and carries
 * failure details.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchResultResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Requested count. */
    private int total;

    /** Successfully executed count. */
    private int success;

    /** Skipped count (invalid state or execution error; does not block the rest). */
    private int skipped;

    /** Failure/skip details for frontend display. */
    @Builder.Default
    private List<BatchItem> items = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BatchItem implements Serializable {

        private static final long serialVersionUID = 1L;

        private Long id;

        /** true = success, false = skipped. */
        private boolean ok;

        /** Skip reason (null on success). */
        private String reason;
    }
}
