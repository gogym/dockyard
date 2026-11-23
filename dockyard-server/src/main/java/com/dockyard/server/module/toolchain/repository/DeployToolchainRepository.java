package com.dockyard.server.module.toolchain.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployToolchain;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * Build toolchain repository
 */
@Mapper
public interface DeployToolchainRepository extends BaseMapper<DeployToolchain> {

    /**
     * Find by name (uniqueness check)
     */
    default DeployToolchain findByName(String name) {
        return selectOne(new LambdaQueryWrapper<DeployToolchain>()
                .eq(DeployToolchain::getName, name));
    }

    /**
     * All toolchains of a machine (serverId is always a real server ID; the platform local
     * machine uses the ID of its is_local=1 record). Returns an empty list when serverId is
     * null (no more server_id=NULL toolchains)
     */
    default List<DeployToolchain> findByServer(Long serverId) {
        if (serverId == null) {
            return List.of();
        }
        LambdaQueryWrapper<DeployToolchain> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployToolchain::getServerId, serverId);
        return selectList(wrapper.orderByAsc(DeployToolchain::getType));
    }

    /**
     * All enabled toolchains (for pipeline step selection)
     */
    default List<DeployToolchain> findEnabled() {
        return selectList(new LambdaQueryWrapper<DeployToolchain>()
                .eq(DeployToolchain::getStatus, 1)
                .orderByAsc(DeployToolchain::getType)
                .orderByAsc(DeployToolchain::getName));
    }

    /**
     * Count toolchains owned by a server (serverId is a real server ID; for the pre-delete
     * reference check)
     */
    default long countByServer(Long serverId) {
        if (serverId == null) {
            return 0L;
        }
        return selectCount(new LambdaQueryWrapper<DeployToolchain>()
                .eq(DeployToolchain::getServerId, serverId));
    }

    /**
     * Delete all toolchains owned by a server (cascade cleanup on server deletion, avoiding
     * dangling references). Matches serverId exactly, so the platform local (host) toolchains
     * with serverId=NULL are never affected
     */
    default int deleteByServer(Long serverId) {
        return delete(new LambdaQueryWrapper<DeployToolchain>()
                .eq(DeployToolchain::getServerId, serverId));
    }
}
