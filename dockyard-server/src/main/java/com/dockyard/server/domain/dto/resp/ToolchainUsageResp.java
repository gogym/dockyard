package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * Toolchain usage references (which service pipelines use it, shown before deletion to prevent accidents)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolchainUsageResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Toolchain ID
     */
    private Long toolchainId;

    /**
     * Services referencing this toolchain (only listed when references exist)
     */
    private List<ServiceRef> services;

    /**
     * Referencing service
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ServiceRef implements Serializable {

        private static final long serialVersionUID = 1L;

        private Long serviceId;

        private String serviceName;
    }
}
