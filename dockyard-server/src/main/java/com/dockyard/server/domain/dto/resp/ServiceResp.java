package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import com.dockyard.server.domain.dto.req.DeployFileDef;
import com.dockyard.server.domain.dto.req.PipelineStepDef;

import java.io.Serializable;
import java.util.List;

/**
 * Service response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServiceResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String name;

    private String displayName;

    private String deployType;

    private String serviceType;

    /**
     * Deploy directory (docker compose project directory)
     */
    private String deployDir;

    /**
     * Pipeline step definitions (ordered)
     */
    private List<PipelineStepDef> pipelineSteps;

    /**
     * Service-level variable group (KEY-VALUE)
     */
    private java.util.Map<String, String> variables;

    /**
     * Default deploy server ID (used by webhook/scheduled triggers)
     */
    private Long defaultServerId;

    /**
     * Build machine server ID (when empty, build steps run on the platform local machine)
     */
    private Long buildServerId;

    /**
     * Webhook trigger token (used to compose the unauthenticated trigger URL)
     */
    private String webhookToken;

    /**
     * Webhook branch matching rule (empty = all branches)
     */
    private String webhookBranch;

    /**
     * Webhook trigger: 1-enabled 0-disabled
     */
    private Integer webhookEnabled;

    /**
     * Scheduled build cron expression
     */
    private String cronExpression;

    /**
     * Scheduled build: 1-enabled 0-disabled
     */
    private Integer cronEnabled;

    /**
     * Send notification on deploy success too: 1-on 0-off
     */
    private Integer notifySuccess;

    /**
     * Selected global notification channel IDs (delivery targets for deploy success/failure notifications)
     */
    private List<Long> notifyChannelIds;

    /**
     * Deploy requires approval: 1-on 0-off
     */
    private Integer approvalRequired;

    /**
     * Auto-clean the local workspace after deploy success: 1-on 0-off
     */
    private Integer cleanWorkspace;

    /**
     * Auto-rollback to the last successful version on deploy failure: 1-on 0-off
     */
    private Integer autoRollback;

    private String healthCheckUrl;

    private Integer healthTimeoutSeconds;

    private Integer healthIntervalSeconds;

    private String defaultTag;

    private String tagEnvKey;

    private String scriptCommands;

    /**
     * Deploy file definitions (stored with the service; delivered to the deploy dir by the deploy_files step)
     */
    private List<DeployFileDef> deployFiles;

    private Integer sortOrder;

    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    private String createdAt;

    private String updatedAt;
}
