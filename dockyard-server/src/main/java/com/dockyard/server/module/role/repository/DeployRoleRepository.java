package com.dockyard.server.module.role.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployRole;
import org.apache.ibatis.annotations.Mapper;

/**
 * Deploy platform role repository
 */
@Mapper
public interface DeployRoleRepository extends BaseMapper<DeployRole> {

    default DeployRole findByCode(String code) {
        LambdaQueryWrapper<DeployRole> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployRole::getCode, code);
        return selectOne(wrapper);
    }
}
