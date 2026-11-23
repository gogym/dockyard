package com.dockyard.server.module.env.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployEnv;
import org.apache.ibatis.annotations.Mapper;

/**
 * Deploy environment repository
 */
@Mapper
public interface DeployEnvRepository extends BaseMapper<DeployEnv> {
}
