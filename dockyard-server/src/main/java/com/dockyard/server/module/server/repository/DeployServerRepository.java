package com.dockyard.server.module.server.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployServer;
import org.apache.ibatis.annotations.Mapper;

/**
 * Target server repository
 */
@Mapper
public interface DeployServerRepository extends BaseMapper<DeployServer> {

    default DeployServer findByName(String name) {
        LambdaQueryWrapper<DeployServer> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployServer::getName, name);
        return selectOne(wrapper);
    }

    default long countByStatus(Integer status) {
        LambdaQueryWrapper<DeployServer> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployServer::getStatus, status);
        return selectCount(wrapper);
    }
}
