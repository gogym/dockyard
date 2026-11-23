package com.dockyard.server.module.monitor.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployAlertLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * Monitor threshold alert record repository
 */
@Mapper
public interface DeployAlertLogRepository extends BaseMapper<DeployAlertLog> {
}
