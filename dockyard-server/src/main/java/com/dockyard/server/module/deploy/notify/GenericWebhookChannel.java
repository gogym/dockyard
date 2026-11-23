package com.dockyard.server.module.deploy.notify;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Generic webhook: POST JSON {"text": body}, fits self-hosted receivers
 */
@Component
public class GenericWebhookChannel extends AbstractWebhookChannel {

    @Override
    public String type() {
        return "webhook";
    }

    @Override
    protected String buildPayload(Map<String, String> config, String text) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("text", text);
        return root.toString();
    }
}
