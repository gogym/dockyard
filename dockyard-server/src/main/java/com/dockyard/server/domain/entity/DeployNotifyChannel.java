package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Global notification channel entity (named channels: deploy notifications are selected per
 * service, alert events are pushed according to receive_alert)
 */
@Data
@TableName("t_deploy_notify_channel")
public class DeployNotifyChannel implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Channel name (e.g. ops group / alert group)
     */
    private String name;

    /**
     * Channel type: dingtalk/wecom/feishu/slack/email/webhook
     */
    private String type;

    /**
     * Channel config (JSON object, e.g. {"webhook":"...","secret":"..."} or email SMTP settings)
     */
    private String config;

    /**
     * Deploy notification message template (supports ${serviceName}/${status}/${taskId}/${tag}/
     * ${triggerBy}/${cost}/${error}/${time} variables; empty = default template)
     */
    private String template;

    /**
     * Receive alert event pushes (patrol failures/threshold alerts): 1-receive 0-do not receive
     */
    private Integer receiveAlert;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Remark
     */
    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
