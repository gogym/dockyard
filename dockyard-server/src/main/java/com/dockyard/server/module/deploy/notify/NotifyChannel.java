package com.dockyard.server.module.deploy.notify;

import java.util.Map;

/**
 * Notification channel abstraction: message delivery implementations per platform
 * (DingTalk/WeCom/Feishu/Slack/email/generic webhook)
 */
public interface NotifyChannel {

    /**
     * Channel type identifier (corresponds to the service config notifyChannel)
     */
    String type();

    /**
     * Send a text message
     *
     * @param config channel config (webhook kinds: webhook/secret; email kind: host/port/username/password/from/to/ssl/subject)
     * @param text   rendered message body
     * @throws Exception delivery failure (the caller swallows it and logs)
     */
    void send(Map<String, String> config, String text) throws Exception;
}
