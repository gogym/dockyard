package com.dockyard.server.module.env.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployServiceEnv;
import org.apache.ibatis.annotations.Mapper;

/**
 * Service x environment deploy config repository
 */
@Mapper
public interface DeployServiceEnvRepository extends BaseMapper<DeployServiceEnv> {
}
