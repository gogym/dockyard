package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Task log line response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskLogResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long taskId;

    private Integer lineNo;

    /**
     * Owning step number (null for task head/tail logs)
     */
    private Integer stepNo;

    private String content;

    private String logTime;
}
