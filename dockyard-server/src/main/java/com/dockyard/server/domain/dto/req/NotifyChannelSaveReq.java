package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.Map;
import java.util.Set;

/**
 * Global notification channel save request (create/update).
 */
@Data
public class NotifyChannelSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Channel ID (empty = create).
     * <p>
     * Only a locator for the update target: the server looks it up by ID and rejects when
     * not found; this field cannot conjure a record into existence. Cross-user modification
     * of someone else's channel is blocked by permission checks, not by this field.
     */
    @Size(min = 1, message = "Invalid channel ID")
    private Long id;

    /**
     * Channel name (e.g. ops group / alert group).
     */
    @NotBlank(message = "Channel name must not be empty")
    @Size(max = 64, message = "Channel name must be at most 64 characters")
    private String name;

    /**
     * Channel type: dingtalk/wecom/feishu/slack/email/webhook.
     */
    @NotBlank(message = "Channel type must not be empty")
    @Pattern(regexp = "^[a-zA-Z0-9._\\-]+$", message = "Channel type allows only letters, digits, dot, underscore and hyphen")
    private String type;

    /**
     * Channel config (e.g. webhook/secret or email SMTP settings).
     * <p>
     * Key count and single-value length are capped here: keys and values are submitted freely
     * by the frontend; without limits, overlong text would go straight into the persisted JSON.
     */
    @Size(max = 20, message = "Channel config allows at most 20 entries")
    private Map<String, String> config;

    /**
     * Deploy notification message template (empty = default template).
     */
    @Size(max = 2000, message = "Message template must be at most 2000 characters")
    private String template;

    /**
     * Whether to receive alert event pushes: 1-receive, 0-not receive.
     */
    @Min(value = 0, message = "Invalid receive-alert flag")
    @Max(value = 1, message = "Invalid receive-alert flag")
    private Integer receiveAlert;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;

    /**
     * Remark.
     */
    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Channel type whitelist: one-to-one with the channel implementations registered on the
     * server; the service layer also rejects types outside the whitelist — this catches them
     * earlier with a readable message.
     */
    public static final Set<String> TYPES = Set.of(
            "dingtalk", "wecom", "feishu", "slack", "email", "webhook");

    /**
     * Cap on channel config key count.
     */
    public static final int MAX_CONFIG_KEYS = 20;

    /**
     * Cap on channel config key name length (key names go verbatim into the persisted JSON
     * and must stay predictable).
     */
    public static final int MAX_CONFIG_KEY_LENGTH = 32;

    /**
     * Cap on channel config value length (a webhook with token is about 300 characters,
     * counted as plaintext before encryption, with ample headroom).
     */
    public static final int MAX_CONFIG_VALUE_LENGTH = 2048;

    /**
     * Validates legality: catches value enums and config key/value constraints that
     * annotations cannot cover (the service layer calls this before mask backfill, keeping
     * invalid key names out of encryption and persistence).
     */
    public void validate() {
        if (type == null || !TYPES.contains(type.trim())) {
            throw new IllegalArgumentException("Invalid notification channel type: " + type + ", only " + TYPES + " are supported");
        }
        if (status != null && (status < 0 || status > 1)) {
            throw new IllegalArgumentException("Invalid status, only 0-disabled / 1-enabled are supported");
        }
        if (receiveAlert != null && (receiveAlert < 0 || receiveAlert > 1)) {
            throw new IllegalArgumentException("Invalid receive-alert flag, only 0-not receive / 1-receive are supported");
        }
        if (config == null) {
            return;
        }
        if (config.size() > MAX_CONFIG_KEYS) {
            throw new IllegalArgumentException("Channel config allows at most " + MAX_CONFIG_KEYS + " entries");
        }
        for (Map.Entry<String, String> entry : config.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("Channel config key name must not be empty");
            }
            if (key.length() > MAX_CONFIG_KEY_LENGTH) {
                throw new IllegalArgumentException("Channel config key name must be at most " + MAX_CONFIG_KEY_LENGTH + " characters: " + key);
            }
            if (!key.matches("^[A-Za-z0-9._\\-]+$")) {
                throw new IllegalArgumentException("Channel config key name allows only letters, digits, dot, underscore and hyphen: " + key);
            }
            String value = entry.getValue();
            if (value != null && value.length() > MAX_CONFIG_VALUE_LENGTH) {
                throw new IllegalArgumentException("Channel config value must be at most " + MAX_CONFIG_VALUE_LENGTH + " characters: " + key);
            }
        }
    }
}
