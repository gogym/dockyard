package com.dockyard.server.module.deploy.notify;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * Feishu group bot: text message, supports signature verification (secret)
 */
@Component
public class FeishuChannel extends AbstractWebhookChannel {

    @Override
    public String type() {
        return "feishu";
    }

    @Override
    protected String buildPayload(Map<String, String> config, String text) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        String secret = cfg(config, "secret");
        if (hasText(secret)) {
            long timestamp = System.currentTimeMillis() / 1000;
            root.put("timestamp", String.valueOf(timestamp));
            root.put("sign", sign(timestamp, secret));
        }
        root.put("msg_type", "text");
        root.putObject("content").put("text", text);
        return root.toString();
    }

    private String sign(long timestamp, String secret) throws Exception {
        String stringToSign = timestamp + "\n" + secret;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(stringToSign.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] signData = mac.doFinal(new byte[]{});
        return Base64.getEncoder().encodeToString(signData);
    }
}
