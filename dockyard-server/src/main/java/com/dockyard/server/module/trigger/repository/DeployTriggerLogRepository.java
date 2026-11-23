package com.dockyard.server.module.trigger.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployTriggerLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * Trigger log repository
 */
@Mapper
public interface DeployTriggerLogRepository extends BaseMapper<DeployTriggerLog> {

    /**
     * Latest trigger log of a service
     */
    default DeployTriggerLog findLastByService(Long serviceId) {
        LambdaQueryWrapper<DeployTriggerLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTriggerLog::getServiceId, serviceId)
                .orderByDesc(DeployTriggerLog::getId)
                .last("LIMIT 1");
        return selectOne(wrapper);
    }
}
