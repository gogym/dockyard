package com.dockyard.server.module.deploy.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dockyard.server.domain.entity.DeployNotifyChannel;
import org.apache.ibatis.annotations.Mapper;

/**
 * Global notification channel repository
 */
@Mapper
public interface DeployNotifyChannelRepository extends BaseMapper<DeployNotifyChannel> {
}
