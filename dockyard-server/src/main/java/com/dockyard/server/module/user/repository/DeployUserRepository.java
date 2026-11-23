package com.dockyard.server.module.user.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployUser;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;

/**
 * Deploy platform user repository.
 */
@Mapper
public interface DeployUserRepository extends BaseMapper<DeployUser> {

    default DeployUser findByAccount(String account) {
        LambdaQueryWrapper<DeployUser> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployUser::getAccount, account);
        return selectOne(wrapper);
    }

    default long countAll() {
        return selectCount(new LambdaQueryWrapper<>());
    }

    /**
     * Invalidates all tokens issued to this user before now (logout, password change, admin reset).
     * Truncated to seconds: JWT iat is second-precision already, so sub-second values would make
     * same-second old-vs-new checks drift with the database's fractional-second rounding
     */
    default void invalidateTokens(Long userId) {
        LambdaUpdateWrapper<DeployUser> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployUser::getId, userId)
               .set(DeployUser::getTokenInvalidBefore, LocalDateTime.now().withNano(0));
        update(null, wrapper);
    }
}
