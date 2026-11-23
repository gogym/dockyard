package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Global notification channel response
 */
@Data
@Builder
public class NotifyChannelResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * Channel name
     */
    private String name;

    /**
     * Channel type: dingtalk/wecom/feishu/slack/email/webhook
     */
    private String type;

    /**
     * Channel config: secret keys (webhook/secret/token/password etc.) are returned
     * masked only, plain keys are returned as-is; use POST /notify/channel/reveal
     * to fetch the original value (notify:edit permission + audit)
     */
    private java.util.Map<String, String> config;

    /**
     * Deployment notification message template (empty = default template)
     */
    private String template;

    /**
     * Whether to receive alert event pushes: 1-receive 0-do not receive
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

    private String createdAt;

    private String updatedAt;
}
