package com.dockyard.server.module.deploy.notify;

import cn.hutool.http.HttpRequest;
import com.dockyard.server.module.server.service.PlatformProxyResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

/**
 * HTTP webhook based notification channel base class: unified webhook resolution, JSON POST
 * and response logging.
 * <p>
 * Outbound requests carry the platform-host proxy per connection (via
 * {@link PlatformProxyResolver}) rather than relying on process-global JVM proxy properties, so
 * notifications and in-process repo browsing share one explicit proxy decision. Internal/private
 * webhook hosts bypass it (the resolver's route returns null); an authenticated proxy is honored
 * through both a pre-emptive {@code Proxy-Authorization} header and the JDK authenticator.
 */
@Slf4j
public abstract class AbstractWebhookChannel implements NotifyChannel {

    protected static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    protected PlatformProxyResolver proxyResolver;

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
        String response = post(url, payload);
        log.info("[{}] notification sent, response={}", type(), response);
    }

    /**
     * POSTs the JSON payload with a 5s timeout, routing through the platform proxy when the target
     * is external (mirrors the previous {@code HttpUtil.post} behavior plus a per-connection proxy)
     */
    private String post(String url, String payload) {
        HttpRequest request = HttpRequest.post(url).body(payload).timeout(5000);
        PlatformProxyResolver.ProxyRoute route = proxyResolver.route(url);
        if (route != null) {
            request.setProxy(route.proxy());
            String auth = route.preemptiveAuth();
            if (auth != null) {
                request.header("Proxy-Authorization", auth);
            }
        }
        return request.execute().body();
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
