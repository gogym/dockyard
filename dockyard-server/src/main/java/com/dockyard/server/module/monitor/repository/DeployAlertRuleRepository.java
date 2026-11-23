package com.dockyard.server.module.monitor.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployAlertRule;
import org.apache.ibatis.annotations.Mapper;

/**
 * Monitor threshold alert rule repository
 */
@Mapper
public interface DeployAlertRuleRepository extends BaseMapper<DeployAlertRule> {
}
