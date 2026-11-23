package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deployable service registry entity (generic management)
 */
@Data
@TableName("t_deploy_service")
public class DeployService implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Service identifier (in the compose scenario = compose service name, unique)
     */
    private String name;

    /**
     * Display name (for page display)
     */
    private String displayName;

    /**
     * Deploy type: docker_compose / custom_script
     */
    private String deployType;

    /**
     * Service type: backend / frontend / infra
     */
    private String serviceType;

    /**
     * Deploy directory (docker compose project directory; required for docker_compose)
     */
    private String deployDir;

    /**
     * Pipeline step definitions (JSON array, each element {type,name,config}; when empty
     * default steps are composed from deploy_type)
     */
    private String pipelineSteps;

    /**
     * Service-level variable group (JSON object {"KEY":"value"}; referenced as ${KEY} in step configs)
     */
    private String variables;

    /**
     * Default deploy server ID (used by webhook/scheduled triggers)
     */
    private Long defaultServerId;

    /**
     * Build machine server ID (when empty, build steps run on the platform local machine)
     */
    private Long buildServerId;

    /**
     * Webhook trigger token (UUID, used to compose the unauthenticated trigger URL)
     */
    private String webhookToken;

    /**
     * Webhook branch matching rule (empty = all; xxx* prefix wildcard; otherwise exact match)
     */
    private String webhookBranch;

    /**
     * Webhook trigger: 1-enabled 0-disabled
     */
    private Integer webhookEnabled;

    /**
     * Scheduled build cron expression (Spring 6-field)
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
     * Selected global notification channel IDs (comma-separated; delivery targets for deploy
     * success/failure notifications)
     */
    private String notifyChannelIds;

    /**
     * Deploy requires approval: 1-on (task enters the awaiting-approval state first) 0-off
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

    /**
     * Health check URL; health check is skipped when empty
     */
    private String healthCheckUrl;

    /**
     * Health check timeout (seconds)
     */
    private Integer healthTimeoutSeconds;

    /**
     * Health check polling interval (seconds)
     */
    private Integer healthIntervalSeconds;

    /**
     * Default image version tag
     */
    private String defaultTag;

    /**
     * Image tag environment variable name (the TAG variable this service references in
     * docker-compose.yml, e.g. GATEWAY_IMAGE_TAG; empty for services with a fixed image and no tag variable)
     */
    private String tagEnvKey;

    /**
     * custom_script type command sequence (JSON array)
     */
    private String scriptCommands;

    /**
     * Deploy file definitions (JSON array, each element {path,content,mode}; delivered to the
     * target server by the deploy_files step)
     */
    private String deployFiles;

    /**
     * Sort order
     */
    private Integer sortOrder;

    /**
     * Remark
     */
    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
