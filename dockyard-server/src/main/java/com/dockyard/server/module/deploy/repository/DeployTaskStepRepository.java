package com.dockyard.server.module.deploy.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployTaskStep;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * Deploy task step repository.
 */
@Mapper
public interface DeployTaskStepRepository extends BaseMapper<DeployTaskStep> {

    /**
     * Finds steps of a task (stepNo ascending)
     */
    default List<DeployTaskStep> findByTaskId(Long taskId) {
        LambdaQueryWrapper<DeployTaskStep> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTaskStep::getTaskId, taskId)
               .orderByAsc(DeployTaskStep::getStepNo);
        return selectList(wrapper);
    }

    /**
     * Finds steps for a batch of tasks (taskId, stepNo ascending; used for inline progress / failure root cause on the list page to avoid N+1)
     */
    default List<DeployTaskStep> findByTaskIds(List<Long> taskIds) {
        LambdaQueryWrapper<DeployTaskStep> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(DeployTaskStep::getTaskId, taskIds)
               .orderByAsc(DeployTaskStep::getTaskId)
               .orderByAsc(DeployTaskStep::getStepNo);
        return selectList(wrapper);
    }

    /**
     * Deletes all step records of a task (cleanup before re-run)
     */
    default int deleteByTaskId(Long taskId) {
        LambdaQueryWrapper<DeployTaskStep> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTaskStep::getTaskId, taskId);
        return delete(wrapper);
    }
}
