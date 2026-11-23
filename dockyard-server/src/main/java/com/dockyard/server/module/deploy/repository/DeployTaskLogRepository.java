package com.dockyard.server.module.deploy.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployTaskLog;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collections;
import java.util.List;

/**
 * Deploy task log repository.
 */
@Mapper
public interface DeployTaskLogRepository extends BaseMapper<DeployTaskLog> {

    /**
     * Fetches up to limit rows starting from the given line number (ascending). limit is a server-side constant, never concatenated from external input
     */
    default List<DeployTaskLog> findFromLine(Long taskId, int fromLine, int limit) {
        LambdaQueryWrapper<DeployTaskLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTaskLog::getTaskId, taskId)
               .gt(fromLine > 0, DeployTaskLog::getLineNo, fromLine)
               .orderByAsc(DeployTaskLog::getLineNo)
               .last("LIMIT " + limit);
        return selectList(wrapper);
    }

    /**
     * Fetches the last limit rows (returned in ascending line order for direct replay)
     */
    default List<DeployTaskLog> findTail(Long taskId, int limit) {
        LambdaQueryWrapper<DeployTaskLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTaskLog::getTaskId, taskId)
               .orderByDesc(DeployTaskLog::getLineNo)
               .last("LIMIT " + limit);
        List<DeployTaskLog> rows = selectList(wrapper);
        Collections.reverse(rows);
        return rows;
    }

    /**
     * Counts log rows after the given line number (to decide whether replay needs truncation)
     */
    default long countAfter(Long taskId, int fromLine) {
        LambdaQueryWrapper<DeployTaskLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTaskLog::getTaskId, taskId)
               .gt(fromLine > 0, DeployTaskLog::getLineNo, fromLine);
        return selectCount(wrapper);
    }
}
