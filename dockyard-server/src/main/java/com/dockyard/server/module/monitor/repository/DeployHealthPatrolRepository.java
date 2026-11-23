package com.dockyard.server.module.monitor.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployHealthPatrol;
import org.apache.ibatis.annotations.Mapper;

/**
 * Service health patrol result repository
 */
@Mapper
public interface DeployHealthPatrolRepository extends BaseMapper<DeployHealthPatrol> {
}
