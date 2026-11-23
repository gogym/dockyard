package com.dockyard.server.module.audit.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployAudit;
import org.apache.ibatis.annotations.Mapper;

/**
 * Operation audit log repository
 */
@Mapper
public interface DeployAuditRepository extends BaseMapper<DeployAudit> {
}
