package com.dockyard.server.module.deploy.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Deploy lease repository: deploy mutual exclusion sinks from in-process to the database, so under multi-instance
 * deployment only one instance can hold the lease for a given mutex key.
 * <p>
 * Acquisition uses a single INSERT ... ON DUPLICATE KEY UPDATE with conditional renewal; the mutex decision is
 * completed atomically in the SQL layer with no check-then-write window. Two implementation constraints:
 * <ul>
 *   <li>ON DUPLICATE KEY UPDATE assignments take effect left to right and later assignments can read earlier
 *       ones' results, so the columns referenced by the renewal condition (lease_expire_at &lt; NOW()) must be
 *       assigned last; otherwise the condition reads values already rewritten by this same statement and the
 *       decision misfires;</li>
 *   <li>the condition uses the single criterion "lease expired", while "the task referenced by the old lease is
 *       no longer running" is handled by {@link #expireDeadLeases()}, whose scan first expires such leases in
 *       place; the two steps together are equivalent to "acquirable when expired or the task is no longer
 *       running". Why split: if the condition referenced both lease_expire_at and task_id, and both columns
 *       must be rewritten by the statement, some assignment would read the other's new value no matter the
 *       ordering — a single statement cannot express it unambiguously.</li>
 * </ul>
 * Status literals in the SQL must stay in sync with the TaskStatus constants (annotation SQL cannot reference
 * Java constants).
 */
@Mapper
public interface DeployLeaseRepository extends BaseMapper<DeployLease> {

    /**
     * Single construction point of the mutex key: the engine-side mutexKey and the lease-side checks must share
     * this source to prevent format drift between the two
     */
    static String serviceKey(Long serverId, String serviceName) {
        return serverId + ":" + serviceName;
    }

    /**
     * Atomically acquires the lease: no lease on the key inserts directly; an existing lease is rewritten to this
     * task only when already expired. Confirming ownership by task_id after the statement is result verification,
     * not check-then-write — the mutex decision already happened inside the upsert; the check merely avoids
     * reporting "acquired" to a caller that actually lost the race.
     *
     * @return true when this task now holds the lease
     */
    default boolean acquire(String serviceKey, Long taskId, String instanceId, int leaseSeconds) {
        insertAcquire(IdWorker.getId(), serviceKey, taskId, instanceId, leaseSeconds);
        return isHeldBy(serviceKey, taskId);
    }

    @Update("""
            INSERT INTO t_deploy_lease
              (id, service_key, task_id, instance_id, lease_expire_at, cancel_requested, create_time, update_time)
            VALUES
              (#{id}, #{serviceKey}, #{taskId}, #{instanceId}, DATE_ADD(NOW(), INTERVAL #{leaseSeconds} SECOND), 0, NOW(), NOW())
            ON DUPLICATE KEY UPDATE
              task_id          = IF(lease_expire_at < NOW(), #{taskId}, task_id),
              instance_id      = IF(lease_expire_at < NOW(), #{instanceId}, instance_id),
              cancel_requested = IF(lease_expire_at < NOW(), 0, cancel_requested),
              update_time      = IF(lease_expire_at < NOW(), NOW(), update_time),
              lease_expire_at  = IF(lease_expire_at < NOW(), DATE_ADD(NOW(), INTERVAL #{leaseSeconds} SECOND), lease_expire_at)
            """)
    int insertAcquire(@Param("id") Long id, @Param("serviceKey") String serviceKey,
                      @Param("taskId") Long taskId, @Param("instanceId") String instanceId,
                      @Param("leaseSeconds") int leaseSeconds);

    /**
     * Releases the lease: deleted only while still owned by this task, to avoid mistakenly deleting a new lease
     * taken over by another task after expiry
     */
    default int release(String serviceKey, Long taskId) {
        LambdaQueryWrapper<DeployLease> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployLease::getServiceKey, serviceKey)
               .eq(DeployLease::getTaskId, taskId);
        return delete(wrapper);
    }

    /**
     * Heartbeat renewal: extends the expiry only while this task still holds the lease (if the lease was taken
     * over after the task reached a terminal state, renewal is a no-op and the owning instance reclaims it)
     */
    @Update("""
            UPDATE t_deploy_lease
            SET lease_expire_at = DATE_ADD(NOW(), INTERVAL #{leaseSeconds} SECOND)
            WHERE service_key = #{serviceKey} AND task_id = #{taskId}
            """)
    int renew(@Param("serviceKey") String serviceKey, @Param("taskId") Long taskId,
              @Param("leaseSeconds") int leaseSeconds);

    /**
     * Whether the service is already occupied (an unexpired lease exists). For business pre-checks: occupied
     * submissions are rejected early; the real mutex decision still lives in {@link #acquire}'s atomic
     * statement — this method only gives a friendlier early rejection
     */
    default boolean isOccupied(Long serverId, String serviceName) {
        LambdaQueryWrapper<DeployLease> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployLease::getServiceKey, serviceKey(serverId, serviceName))
               .ge(DeployLease::getLeaseExpireAt, LocalDateTime.now());
        return selectCount(wrapper) > 0;
    }

    /**
     * Whether the given task currently holds the lease (no expiry check; ownership is confirmed by key + task only)
     */
    default boolean isHeldBy(String serviceKey, Long taskId) {
        LambdaQueryWrapper<DeployLease> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployLease::getServiceKey, serviceKey)
               .eq(DeployLease::getTaskId, taskId);
        return selectCount(wrapper) > 0;
    }

    default DeployLease findByServiceKey(String serviceKey) {
        LambdaQueryWrapper<DeployLease> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployLease::getServiceKey, serviceKey);
        return selectOne(wrapper);
    }

    default DeployLease findByTaskId(Long taskId) {
        LambdaQueryWrapper<DeployLease> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployLease::getTaskId, taskId);
        return selectOne(wrapper);
    }

    /**
     * All leases held by this instance (iteration entry for heartbeat renewal / cancel polling / leak reclamation)
     */
    default List<DeployLease> findByInstanceId(String instanceId) {
        LambdaQueryWrapper<DeployLease> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployLease::getInstanceId, instanceId);
        return selectList(wrapper);
    }

    /**
     * Sets the cross-instance cancel flag: the instance owning the task may be one that does not process cancel
     * requests directly, so the owning instance picks the flag up by polling and lands the cancellation
     *
     * @return true when the lease exists and was flagged (a released lease means the task ended long ago; the caller falls back to residual-state convergence)
     */
    default boolean markCancelRequested(Long taskId) {
        LambdaUpdateWrapper<DeployLease> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployLease::getTaskId, taskId)
               .set(DeployLease::getCancelRequested, 1);
        return update(null, wrapper) > 0;
    }

    /**
     * Expires in place the unexpired leases whose referenced task is no longer pending/running:
     * covers residual paths such as the owner thread finishing the task but failing to release the lease, or a
     * manually modified status. This keeps the acquisition condition "expiry time only" while equivalently
     * achieving "or the task is no longer running"
     *
     * @return the number of leases expired by this call
     */
    @Update("""
            UPDATE t_deploy_lease l
            SET l.lease_expire_at = DATE_SUB(NOW(), INTERVAL 1 SECOND)
            WHERE l.lease_expire_at >= NOW()
              AND EXISTS (SELECT 1 FROM t_deploy_task t
                          WHERE t.id = l.task_id AND t.status NOT IN ('pending', 'running'))
            """)
    int expireDeadLeases();
}
