package com.dockyard.server.module.group.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployGroup;
import org.apache.ibatis.annotations.Mapper;

/**
 * Service orchestration group repository
 */
@Mapper
public interface DeployGroupRepository extends BaseMapper<DeployGroup> {
}
