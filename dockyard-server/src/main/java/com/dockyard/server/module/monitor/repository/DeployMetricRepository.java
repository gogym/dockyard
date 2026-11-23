package com.dockyard.server.module.monitor.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployMetric;
import org.apache.ibatis.annotations.Mapper;

/**
 * Server resource metric repository
 */
@Mapper
public interface DeployMetricRepository extends BaseMapper<DeployMetric> {
}
