package com.dockyard.server.module.deploy.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployTask;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.List;
import com.dockyard.server.common.TaskStatus;

/**
 * Deploy task repository.
 */
@Mapper
public interface DeployTaskRepository extends BaseMapper<DeployTask> {

    /**
     * Finds all pending/running tasks (watchdog / reconciliation)
     */
    default List<DeployTask> findUnfinished() {
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(DeployTask::getStatus, TaskStatus.PENDING, TaskStatus.RUNNING);
        return selectList(wrapper);
    }

    /**
     * Finds the most recent successful deploy of a service on a server (for rollback, excluding the current tag)
     */
    default DeployTask findLastSuccess(Long serverId, String serviceName, String excludeTag) {
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTask::getServerId, serverId)
               .eq(DeployTask::getServiceName, serviceName)
               .eq(DeployTask::getStatus, TaskStatus.SUCCESS)
               .ne(excludeTag != null && !excludeTag.isEmpty(), DeployTask::getDeployTag, excludeTag)
               .orderByDesc(DeployTask::getEndTime)
               .last("LIMIT 1");
        return selectOne(wrapper);
    }

    /**
     * Finds the most recent successful task that deployed a specific version of a service on a server
     * (versioned rollback reuses that deploy's profile and other launch params to "restore the state of that deploy")
     */
    default DeployTask findLastSuccessByTag(Long serverId, String serviceName, String tag) {
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTask::getServerId, serverId)
               .eq(DeployTask::getServiceName, serviceName)
               .eq(DeployTask::getStatus, TaskStatus.SUCCESS)
               .eq(DeployTask::getDeployTag, tag)
               .orderByDesc(DeployTask::getEndTime)
               .last("LIMIT 1");
        return selectOne(wrapper);
    }

    /**
     * Finds tasks created after the given time (workbench stats)
     */
    default List<DeployTask> findSince(LocalDateTime since) {
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.ge(DeployTask::getCreatedAt, since);
        return selectList(wrapper);
    }

    /**
     * Finds unfinished tasks (running/pending/awaiting approval, workbench stats)
     */
    default List<DeployTask> findActive() {
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(DeployTask::getStatus, TaskStatus.PENDING, TaskStatus.RUNNING, TaskStatus.AWAITING_APPROVAL);
        return selectList(wrapper);
    }

    /**
     * Finds IDs of services successfully deployed on the given server (deduplicated, for the server status page filter)
     */
    default List<Long> findSuccessServiceIds(Long serverId) {
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTask::getServerId, serverId)
               .eq(DeployTask::getStatus, TaskStatus.SUCCESS)
               .select(DeployTask::getServiceId);
        return selectList(wrapper).stream()
               .map(DeployTask::getServiceId)
               .distinct()
               .toList();
    }

    /**
     * Approval pass: flips to pending only while the task is still awaiting approval (with multi-instance
     * deployments, double clicks, or batch approvals containing duplicate ids, "check status then
     * updateById" would let multiple callers pass validation and enqueue the same task, producing two
     * execution threads for one taskId and defeating both the mutex and the state machine).
     * Gated resume (retryFromTaskId non-null, pointing at the task itself) also records the source
     * and clears the error message
     *
     * @return true when this call won the enqueue right
     */
    default boolean casApprove(Long id, Long retryFromTaskId) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, id)
               .eq(DeployTask::getStatus, TaskStatus.AWAITING_APPROVAL)
               .set(DeployTask::getStatus, TaskStatus.PENDING)
               .set(retryFromTaskId != null, DeployTask::getRetryFromTaskId, retryFromTaskId)
               .set(retryFromTaskId != null, DeployTask::getErrorMsg, null);
        return update(null, wrapper) > 0;
    }

    /**
     * Approval reject: lands the canceled terminal state only while still awaiting approval; same semantics as {@link #casApprove}
     */
    default boolean casReject(Long id, String errorMsg, LocalDateTime endTime) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, id)
               .eq(DeployTask::getStatus, TaskStatus.AWAITING_APPROVAL)
               .set(DeployTask::getStatus, TaskStatus.CANCELED)
               .set(DeployTask::getEndTime, endTime)
               .set(DeployTask::getErrorMsg, errorMsg);
        return update(null, wrapper) > 0;
    }

    /**
     * Enqueue-failure rollback: returns the task to awaiting approval only if no engine thread has
     * taken it over yet (still pending); otherwise it would hang in pending until the watchdog
     * converges it on timeout
     */
    default boolean casBackToAwaitingApproval(Long id) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, id)
               .eq(DeployTask::getStatus, TaskStatus.PENDING)
               .set(DeployTask::getStatus, TaskStatus.AWAITING_APPROVAL);
        return update(null, wrapper) > 0;
    }

    /**
     * Lands a failed terminal state after enqueue rejection (e.g. lease grab failure): effective only
     * while the task is still pending. The engine throws on lease grab failure without touching the
     * status, so a persisted pending row would have no thread to execute it, the list would keep
     * showing "pending" until instance restart reconciliation, users would never see the failure
     * reason, and the zombie task would keep occupying the service slot (the mutex check by
     * service_key sees no lease so it would not block, but the status would be wrong).
     * CAS rather than updateById: never overwrite the status if another thread has truly taken over
     */
    default boolean casFailPending(Long id, String errorMsg, LocalDateTime endTime) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, id)
               .eq(DeployTask::getStatus, TaskStatus.PENDING)
               .set(DeployTask::getStatus, TaskStatus.FAILED)
               .set(DeployTask::getEndTime, endTime)
               .set(DeployTask::getErrorMsg, errorMsg);
        return update(null, wrapper) > 0;
    }
}
