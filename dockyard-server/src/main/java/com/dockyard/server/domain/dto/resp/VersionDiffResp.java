package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * Version diff response (step snapshots of the tasks on both sides; sensitive fields in
 * config are enc: ciphertext)
 */
@Data
@Builder
public class VersionDiffResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Left-side (older version) snapshot
     */
    private VersionSnapshot left;

    /**
     * Right-side (newer version) snapshot
     */
    private VersionSnapshot right;

    /**
     * Single-side version snapshot
     */
    @Data
    @Builder
    public static class VersionSnapshot implements Serializable {

        private static final long serialVersionUID = 1L;

        private Long taskId;

        private String tag;

        private String profile;

        private String triggerType;

        private String triggerBy;

        private String endTime;

        /**
         * Step snapshots (ordered by step number)
         */
        private List<StepSnapshot> steps;
    }

    /**
     * Step snapshot (frozen PipelineStepDef content)
     */
    @Data
    @Builder
    public static class StepSnapshot implements Serializable {

        private static final long serialVersionUID = 1L;

        private Integer stepNo;

        private String type;

        private String name;

        /**
         * Step config (Map returned as-is)
         */
        private Map<String, Object> config;

        private String condition;

        private Boolean continueOnError;

        private Boolean manualConfirm;
    }
}
