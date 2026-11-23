package com.dockyard.server.module.deploy.notify;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * WeCom (WeChat Work) group bot: text message
 */
@Component
public class WeComChannel extends AbstractWebhookChannel {

    @Override
    public String type() {
        return "wecom";
    }

    @Override
    protected String buildPayload(Map<String, String> config, String text) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("msgtype", "text");
        root.putObject("text").put("content", text);
        return root.toString();
    }
}
