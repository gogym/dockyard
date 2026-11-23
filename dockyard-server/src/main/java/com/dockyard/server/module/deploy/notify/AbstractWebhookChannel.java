package com.dockyard.server.module.deploy.notify;

import cn.hutool.http.HttpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * HTTP webhook based notification channel base class: unified webhook resolution, JSON POST
 * and response logging
 */
@Slf4j
public abstract class AbstractWebhookChannel implements NotifyChannel {

    protected static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * Resolve the webhook URL from the channel config (throws when missing)
     */
    protected String resolveWebhook(Map<String, String> config) {
        String webhook = config == null ? null : config.get("webhook");
        if (webhook == null || webhook.isBlank()) {
            throw new IllegalArgumentException(type() + " channel has no webhook URL configured");
        }
        return webhook.trim();
    }

    /**
     * Build the message body JSON (format differs per platform)
     */
    protected abstract String buildPayload(Map<String, String> config, String text) throws Exception;

    @Override
    public void send(Map<String, String> config, String text) throws Exception {
        String webhook = resolveWebhook(config);
        String url = signUrl(webhook, config);
        String payload = buildPayload(config, text);
        String response = HttpUtil.post(url, payload, 5000);
        log.info("[{}] notification sent, response={}", type(), response);
    }

    /**
     * Channels requiring URL signing may override (e.g. DingTalk); returns the URL as-is by default
     */
    protected String signUrl(String webhook, Map<String, String> config) {
        return webhook;
    }

    protected String cfg(Map<String, String> config, String key) {
        return config == null ? null : config.get(key);
    }

    protected boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
