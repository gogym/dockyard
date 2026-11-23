package com.dockyard.server.module.deploy.notify;

import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * DingTalk group bot: text message, supports signed-url security setting (secret)
 */
@Slf4j
@Component
public class DingTalkChannel extends AbstractWebhookChannel {

    @Override
    public String type() {
        return "dingtalk";
    }

    @Override
    protected String buildPayload(Map<String, String> config, String text) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("msgtype", "text");
        root.putObject("text").put("content", text);
        return root.toString();
    }

    @Override
    protected String signUrl(String webhook, Map<String, String> config) {
        String secret = cfg(config, "secret");
        if (!hasText(secret)) {
            return webhook;
        }
        try {
            long timestamp = System.currentTimeMillis();
            String stringToSign = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signData = mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8));
            String sign = URLEncoder.encode(Base64.getEncoder().encodeToString(signData), StandardCharsets.UTF_8);
            String sep = webhook.contains("?") ? "&" : "?";
            return webhook + sep + "timestamp=" + timestamp + "&sign=" + sign;
        } catch (Exception e) {
            log.warn("[dingtalk] failed to sign the url, falling back to the raw webhook", e);
            return webhook;
        }
    }
}
