package com.dockyard.server.module.token.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployApiToken;
import org.apache.ibatis.annotations.Mapper;

/**
 * API Token Repository
 */
@Mapper
public interface ApiTokenRepository extends BaseMapper<DeployApiToken> {
}
