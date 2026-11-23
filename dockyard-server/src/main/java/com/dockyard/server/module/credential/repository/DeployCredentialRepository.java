package com.dockyard.server.module.credential.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployCredential;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * Deploy credential repository
 */
@Mapper
public interface DeployCredentialRepository extends BaseMapper<DeployCredential> {

    default DeployCredential findByName(String name) {
        LambdaQueryWrapper<DeployCredential> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployCredential::getName, name);
        return selectOne(wrapper);
    }

    default List<DeployCredential> findEnabled() {
        LambdaQueryWrapper<DeployCredential> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployCredential::getStatus, 1)
               .orderByAsc(DeployCredential::getName);
        return selectList(wrapper);
    }
}
