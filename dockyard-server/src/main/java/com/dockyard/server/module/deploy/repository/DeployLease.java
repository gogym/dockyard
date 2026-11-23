package com.dockyard.server.module.deploy.repository;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deploy lease entity (database-backed deploy mutex, replacing in-process runningKeys in multi-instance deployments)
 * <p>
 * Deliberately kept in this module's repository package instead of a shared entity layer:
 * a lease is a pure runtime coordination structure consumed only by the engine and watchdog,
 * never carried in req/resp payloads, so keeping it here fully isolates multi-instance
 * changes from the shared entity layer.
 */
@Data
@TableName("t_deploy_lease")
public class DeployLease implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Mutex key: serverId:serviceName, identical to the engine's mutexKey (unique index column)
     */
    private String serviceKey;

    /**
     * Task ID currently holding the lease
     */
    private Long taskId;

    /**
     * Owner instance identity (hostname + PID + startup UUID, see InstanceId)
     */
    private String instanceId;

    /**
     * Lease expiry: the owner renews it every heartbeat; once expired the owner is considered lost and the lease can be preempted
     */
    private LocalDateTime leaseExpireAt;

    /**
     * Cross-instance cancel flag: 1 = the owner instance performs the cancel on its next scheduler pass (the cancel request may land on any instance)
     */
    private Integer cancelRequested;

    /**
     * Creation time
     */
    private LocalDateTime createTime;

    /**
     * Update time
     */
    private LocalDateTime updateTime;
}
