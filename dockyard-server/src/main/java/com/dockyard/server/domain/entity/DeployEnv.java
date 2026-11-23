package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Deploy environment entity (dev/staging/prod etc.; promotion chain, release window, freeze period)
 */
@Data
@TableName("t_deploy_env")
public class DeployEnv implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Environment code (unique, e.g. dev/staging/prod)
     */
    private String code;

    /**
     * Environment name
     */
    private String name;

    /**
     * Display sort order
     */
    private Integer sortOrder;

    /**
     * Promotion source environment ID (NULL = can be deployed directly; serial promotion chain)
     */
    private Long promoteFrom;

    /**
     * Deployment to this env requires approval: 1 yes 0 no
     */
    private Integer requireApproval;

    /**
     * Release window switch: 1-enabled 0-off
     */
    private Integer windowEnabled;

    /**
     * Window start (inclusive)
     */
    private LocalTime windowStart;

    /**
     * Window end (inclusive)
     */
    private LocalTime windowEnd;

    /**
     * Window active days (1-Mon ... 7-Sun, comma-separated, empty = every day)
     */
    private String windowDays;

    /**
     * Freeze period: 1-frozen (new releases blocked) 0-normal
     */
    private Integer frozen;

    /**
     * Freeze reason
     */
    private String frozenReason;

    /**
     * Auto-unfreeze time (empty = manual unfreeze)
     */
    private LocalDateTime freezeUntil;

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
