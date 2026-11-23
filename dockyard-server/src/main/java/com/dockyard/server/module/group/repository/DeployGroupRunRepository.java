package com.dockyard.server.module.group.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployGroupRun;
import org.apache.ibatis.annotations.Mapper;

/**
 * Orchestration group release run record repository
 */
@Mapper
public interface DeployGroupRunRepository extends BaseMapper<DeployGroupRun> {
}
