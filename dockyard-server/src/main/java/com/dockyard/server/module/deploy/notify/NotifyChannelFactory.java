package com.dockyard.server.module.deploy.notify;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Notification channel factory: finds a channel by type; when no channel type is explicitly
 * configured, detects it from the webhook URL (backward compatibility)
 */
@Component
public class NotifyChannelFactory {

    private final Map<String, NotifyChannel> channels = new HashMap<>();

    public NotifyChannelFactory(List<NotifyChannel> channelList) {
        for (NotifyChannel channel : channelList) {
            channels.put(channel.type(), channel);
        }
    }

    /**
     * Get a channel by type; throws on unknown type
     */
    public NotifyChannel get(String type) {
        NotifyChannel channel = channels.get(type);
        if (channel == null) {
            throw new IllegalArgumentException("Unsupported notification channel type: " + type);
        }
        return channel;
    }

    /**
     * Whether the channel type is supported
     */
    public boolean supports(String type) {
        return type != null && channels.containsKey(type);
    }

    /**
     * Detect the channel from the webhook URL when no type is configured: Feishu / WeCom /
     * Slack / DingTalk
     */
    public NotifyChannel detectByWebhook(String webhook) {
        if (webhook == null || webhook.isBlank()) {
            return null;
        }
        if (webhook.contains("open.feishu.cn")) {
            return get("feishu");
        }
        if (webhook.contains("qyapi.weixin.qq.com")) {
            return get("wecom");
        }
        if (webhook.contains("hooks.slack.com")) {
            return get("slack");
        }
        // DingTalk and the default format (msgtype/text.content) match
        return get("dingtalk");
    }
}
