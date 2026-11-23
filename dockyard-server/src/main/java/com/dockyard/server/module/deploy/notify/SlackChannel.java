package com.dockyard.server.module.deploy.notify;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Slack incoming webhook: {text} message
 */
@Component
public class SlackChannel extends AbstractWebhookChannel {

    @Override
    public String type() {
        return "slack";
    }

    @Override
    protected String buildPayload(Map<String, String> config, String text) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("text", text);
        return root.toString();
    }
}
