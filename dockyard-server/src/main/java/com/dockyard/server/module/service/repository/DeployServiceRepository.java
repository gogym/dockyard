package com.dockyard.server.module.service.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployService;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * Deployable service registry repository
 */
@Mapper
public interface DeployServiceRepository extends BaseMapper<DeployService> {

    default DeployService findByName(String name) {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployService::getName, name);
        return selectOne(wrapper);
    }

    default List<DeployService> findEnabled() {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployService::getStatus, 1)
               .orderByAsc(DeployService::getSortOrder);
        return selectList(wrapper);
    }

    default List<DeployService> findCronEnabled() {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployService::getCronEnabled, 1)
               .eq(DeployService::getStatus, 1);
        return selectList(wrapper);
    }

    default DeployService findByWebhookToken(String token) {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployService::getWebhookToken, token);
        return selectOne(wrapper);
    }

    /**
     * Explicitly point services without a build machine to the built-in local-platform record
     * (one-off migration after the local machine was added via UI; idempotent)
     */
    default int updateNullBuildServerToLocal(Long localServerId) {
        LambdaUpdateWrapper<DeployService> wrapper = new LambdaUpdateWrapper<>();
        wrapper.isNull(DeployService::getBuildServerId)
                .set(DeployService::getBuildServerId, localServerId);
        return update(null, wrapper);
    }

    /**
     * Services referencing the given server (as build machine or default deploy target;
     * for the pre-delete reference check)
     */
    default List<DeployService> findByServerReference(Long serverId) {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployService::getBuildServerId, serverId)
                .or()
                .eq(DeployService::getDefaultServerId, serverId);
        return selectList(wrapper);
    }
}
