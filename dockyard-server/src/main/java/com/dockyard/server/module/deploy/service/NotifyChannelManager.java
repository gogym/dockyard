package com.dockyard.server.module.deploy.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.module.deploy.notify.NotifyChannelFactory;
import com.dockyard.server.module.deploy.repository.DeployNotifyChannelRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.entity.DeployNotifyChannel;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.NotifyChannelSaveReq;
import com.dockyard.server.domain.dto.resp.NotifyChannelResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Global notification channel management: named-channel CRUD + channel resolution for service
 * selection and alert pushes
 * <p>
 * Channel params and template are stored with the channel; deploy notifications are delivered to the
 * channel IDs selected by a service, patrol failures and threshold alerts go uniformly to enabled
 * channels with receive_alert=1.
 * <p>
 * Secret keys in channel params (webhook URLs, signing secrets, SMTP passwords etc.) are encrypted
 * with {@link CredentialCipher} from the credential module; responses return masks only, and plaintext
 * appears only during delivery and reveal.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyChannelManager {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Exact secret-key list: the value itself is a credential. Webhook URLs embed access_token/key
     * (DingTalk/WeCom/Slack put credentials in the query string or path), so the whole URL is treated
     * as a credential
     */
    private static final Set<String> SECRET_KEYS = Set.of("webhook", "secret", "token", "password");

    /**
     * Secret-key name fragments: fallback classification by name for new channel param keys, so a
     * missing exact entry never stores a new secret in plaintext
     */
    private static final List<String> SECRET_KEY_HINTS = List.of("secret", "token", "password", "credential");

    /**
     * Mask placeholder: secret values in responses end with this; on save it identifies "the user did
     * not change it"
     */
    private static final String MASK = "******";

    /**
     * Ciphertext prefix, same value as {@link CredentialCipher}'s internal PREFIX (that constant is
     * private, this copy only recognizes the legacy format — "encrypt again or decrypt" — without
     * duplicating the crypto implementation)
     */
    private static final String CIPHER_PREFIX = "enc1:";

    private final DeployNotifyChannelRepository channelRepository;
    private final DeployServiceRepository serviceRepository;
    private final NotifyChannelFactory channelFactory;
    private final CredentialCipher credentialCipher;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Channel list (disabled included, newest first); secret keys return masks only
     */
    public List<NotifyChannelResp> list() {
        LambdaQueryWrapper<DeployNotifyChannel> wrapper = new LambdaQueryWrapper<>();
        wrapper.orderByDesc(DeployNotifyChannel::getCreatedAt);
        List<NotifyChannelResp> list = new ArrayList<>();
        for (DeployNotifyChannel channel : channelRepository.selectList(wrapper)) {
            list.add(toResp(channel));
        }
        return list;
    }

    /**
     * Saves a channel (create/update); validates type and params, encrypts secret keys before storage
     */
    public NotifyChannelResp save(NotifyChannelSaveReq req) {
        req.validate();
        String type = req.getType().trim();
        if (!channelFactory.supports(type)) {
            throw new IllegalArgumentException("Unsupported notification channel type: " + type);
        }

        DeployNotifyChannel channel = req.getId() == null
                ? new DeployNotifyChannel()
                : channelRepository.selectById(req.getId());
        if (channel == null) {
            throw new IllegalArgumentException("Notification channel not found or already deleted");
        }

        Map<String, String> config = req.getConfig() == null ? new HashMap<>() : new HashMap<>(req.getConfig());
        // Inherit stored secrets before validation: secret keys in responses are masks, so when the
        // front end submits them back they must not be blank-checked as masks, nor let the placeholder
        // overwrite the stored real value (the classic mask-writeback bug)
        Map<String, String> stored = req.getId() == null ? Map.<String, String>of() : deserializeConfig(channel.getConfig());
        inheritMaskedSecrets(config, stored);
        validateConfig(type, config);

        channel.setName(req.getName().trim());
        channel.setType(type);
        channel.setConfig(serializeConfig(encryptSecretValues(config)));
        channel.setTemplate(req.getTemplate() == null || req.getTemplate().isBlank() ? null : req.getTemplate().trim());
        channel.setReceiveAlert(req.getReceiveAlert() != null && req.getReceiveAlert() == 1 ? 1 : 0);
        channel.setStatus(req.getStatus() != null && req.getStatus() == 1 ? 1 : 0);
        channel.setRemark(req.getRemark() == null || req.getRemark().isBlank() ? null : req.getRemark().trim());
        if (channel.getId() == null) {
            channelRepository.insert(channel);
        } else {
            channelRepository.updateById(channel);
        }
        log.info("Saved notification channel: {} ({})", channel.getName(), channel.getType());
        return toResp(channel);
    }

    /**
     * Deletes a channel; rejected while referenced by services (unreference it in service editing first)
     */
    public void delete(Long id) {
        DeployNotifyChannel channel = channelRepository.selectById(id);
        if (channel == null) {
            throw new IllegalArgumentException("Notification channel not found or already deleted");
        }
        Long refs = serviceRepository.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<DeployService>()
                        .apply("FIND_IN_SET({0}, notify_channel_ids)", String.valueOf(id)));
        if (refs != null && refs > 0) {
            throw new IllegalArgumentException("Channel [" + channel.getName() + "] is used by " + refs + " service(s); unreference it in service editing first");
        }
        channelRepository.deleteById(id);
        log.info("Deleted notification channel: {}", channel.getName());
    }

    /**
     * Fetches a channel by ID (disabled included, for test sends); throws when missing
     */
    public DeployNotifyChannel getById(Long id) {
        DeployNotifyChannel channel = channelRepository.selectById(id);
        if (channel == null) {
            throw new IllegalArgumentException("Notification channel not found or already deleted");
        }
        return channel;
    }

    /**
     * Resolves enabled channels from a service's selected channel ID list (selection order preserved;
     * unselected or disabled entries skipped)
     */
    public List<DeployNotifyChannel> resolveEnabled(List<Long> channelIds) {
        if (channelIds == null || channelIds.isEmpty()) {
            return List.of();
        }
        List<DeployNotifyChannel> result = new ArrayList<>(channelIds.size());
        for (Long id : channelIds) {
            DeployNotifyChannel channel = id == null ? null : channelRepository.selectById(id);
            if (channel != null && channel.getStatus() != null && channel.getStatus() == 1) {
                result.add(channel);
            }
        }
        return result;
    }

    /**
     * Enabled channels that receive alert pushes (patrol failures / threshold alerts)
     */
    public List<DeployNotifyChannel> alertChannels() {
        LambdaQueryWrapper<DeployNotifyChannel> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployNotifyChannel::getReceiveAlert, 1)
                .eq(DeployNotifyChannel::getStatus, 1);
        return channelRepository.selectList(wrapper);
    }

    /**
     * Validates channel params: webhook types need a URL; email needs SMTP host/username/recipients
     */
    private void validateConfig(String type, Map<String, String> config) {
        if ("email".equals(type)) {
            boolean ok = notBlank(config.get("host")) && notBlank(config.get("username")) && notBlank(config.get("to"));
            if (!ok) {
                throw new IllegalArgumentException("Email channels need SMTP host, username, and recipients");
            }
            return;
        }
        if (!notBlank(config.get("webhook"))) {
            throw new IllegalArgumentException("The notification channel's webhook URL is required");
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Whether a key is a secret key: exact list + name-fragment fallback
     */
    private static boolean isSecretKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.trim().toLowerCase();
        if (SECRET_KEYS.contains(normalized)) {
            return true;
        }
        for (String hint : SECRET_KEY_HINTS) {
            if (normalized.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a value is the mask placeholder: masks generated by this class all end with ******
     * (webhook masks look like https://host/******)
     */
    private static boolean looksMasked(String value) {
        return value != null && value.contains(MASK);
    }

    /**
     * Encrypts secret-key values and returns params ready for storage; normal keys stay as-is for
     * listing and debugging. Null values are not stored; empty strings for secret keys (explicitly
     * cleared by the user) stay as-is, letting channel implementations treat them as "unconfigured";
     * values already carrying the ciphertext prefix (stored originals backfilled after a decrypt
     * failure) are not encrypted again, avoiding wrapping ciphertext as if it were plaintext
     */
    private Map<String, String> encryptSecretValues(Map<String, String> config) {
        Map<String, String> stored = new HashMap<>();
        for (Map.Entry<String, String> entry : config.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (isSecretKey(key) && !value.isBlank() && !value.startsWith(CIPHER_PREFIX)) {
                stored.put(key, credentialCipher.encrypt(value));
            } else {
                stored.put(key, value);
            }
        }
        return stored;
    }

    /**
     * Decrypts secret-key values into plaintext params ready for delivery.
     * <p>
     * Legacy compatibility: historical plaintext without the ciphertext prefix returns as-is; prefixed
     * values failing decryption (usually a rotated master key) are treated as plaintext with a warning,
     * so legacy channels do not die outright — a send error at worst, far easier to diagnose than an
     * unusable channel
     */
    private Map<String, String> decryptSecretValues(Map<String, String> stored) {
        Map<String, String> plain = new HashMap<>();
        for (Map.Entry<String, String> entry : stored.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (isSecretKey(key) && value.startsWith(CIPHER_PREFIX)) {
                String decrypted = credentialCipher.decrypt(value);
                if (decrypted == null) {
                    log.warn("Failed to decrypt a notification channel's secret key, treating it as plaintext (check the encryption master key or re-enter the channel): key={}", key);
                    plain.put(key, value);
                } else {
                    plain.put(key, decrypted);
                }
            } else {
                plain.put(key, value);
            }
        }
        return plain;
    }

    /**
     * Masks a secret-key value: webhooks keep scheme://host so the platform is recognizable, while
     * access_token/key embedded in path or query string are credential material and never leave the server
     */
    private String maskSecretValue(String key, String plain) {
        if (!"webhook".equals(key)) {
            return MASK;
        }
        try {
            URI uri = URI.create(plain.trim());
            if (uri.getHost() == null) {
                return MASK;
            }
            StringBuilder mask = new StringBuilder();
            if (uri.getScheme() != null) {
                mask.append(uri.getScheme()).append("://");
            }
            if (uri.getUserInfo() != null) {
                mask.append("***@");
            }
            mask.append(uri.getHost());
            if (uri.getPort() > 0) {
                mask.append(':').append(uri.getPort());
            }
            return mask.append('/').append(MASK).toString();
        } catch (IllegalArgumentException e) {
            return MASK;
        }
    }

    /**
     * Response params: secret keys masked, normal keys plaintext
     */
    private Map<String, String> maskedConfig(Map<String, String> plainConfig) {
        Map<String, String> masked = new HashMap<>();
        for (Map.Entry<String, String> entry : plainConfig.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (value == null) {
                continue;
            }
            masked.put(key, isSecretKey(key) && !value.isBlank() ? maskSecretValue(key, value) : value);
        }
        return masked;
    }

    /**
     * Mask writeback handling: when the front end submits the response's masks back as-is, the stored
     * real values are inherited instead of the placeholder; submitting a mask when the store has no
     * matching secret means a new channel with the real value missing — reject outright instead of
     * silently dropping.
     * <p>
     * Secret keys missing from the submission likewise inherit stored values (responses never backfill
     * plaintext, so the front end cannot carry these keys back); an explicit empty string means clearing
     * that secret item and takes effect as submitted
     */
    private void inheritMaskedSecrets(Map<String, String> submitted, Map<String, String> storedPlain) {
        for (Map.Entry<String, String> entry : submitted.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (!isSecretKey(key) || !looksMasked(value)) {
                continue;
            }
            String previous = storedPlain.get(key);
            if (previous == null || previous.isBlank()) {
                throw new IllegalArgumentException("Channel param [" + key + "] is still the masked placeholder; enter the real value");
            }
            entry.setValue(previous);
        }
        for (Map.Entry<String, String> entry : storedPlain.entrySet()) {
            String key = entry.getKey();
            if (isSecretKey(key) && !submitted.containsKey(key)) {
                submitted.put(key, entry.getValue());
            }
        }
    }

    /**
     * Serializes channel params to JSON (run {@link #encryptSecretValues} over secret keys before storage)
     */
    private String serializeConfig(Map<String, String> config) {
        if (config.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize channel params", e);
        }
    }

    /**
     * Deserializes channel params from JSON and decrypts secret keys, returning plaintext params ready
     * for delivery.
     * <p>
     * The single channel-param parsing entry point in the codebase (NotifyService's duplicate
     * implementation was removed; delivery always parses through this); the return value contains raw
     * credentials — never return it to the front end directly, use {@link #toResp} for responses
     */
    public Map<String, String> deserializeConfig(String json) {
        if (json == null || json.isBlank()) {
            return new HashMap<>();
        }
        try {
            Map<String, String> map = objectMapper.readValue(json, new TypeReference<Map<String, String>>() { });
            return decryptSecretValues(map == null ? new HashMap<>() : map);
        } catch (Exception e) {
            log.warn("Failed to parse channel params, treating as empty config", e);
            return new HashMap<>();
        }
    }

    /**
     * Parses the service's selected channel-ID string into a list (tolerates nulls and bad formats)
     */
    public List<Long> parseChannelIds(String channelIds) {
        if (channelIds == null || channelIds.isBlank()) {
            return List.of();
        }
        try {
            return Arrays.stream(channelIds.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(Long::valueOf)
                    .toList();
        } catch (Exception e) {
            log.warn("Failed to parse the service's notification channel IDs: {}", channelIds);
            return List.of();
        }
    }

    /**
     * Reveals a channel's secret plaintext (for edit backfill): called only by the reveal endpoint,
     * gated by the notify:edit permission and audit; list/save responses always return masks only
     */
    public Map<String, String> revealConfig(Long id) {
        return deserializeConfig(getById(id).getConfig());
    }

    /**
     * Test params for an in-editing (not yet stored) channel: used as plaintext, but mask placeholders
     * are intercepted — sending ****** as if it were a real webhook is the easiest regression to miss;
     * values with the ciphertext prefix are decrypted per the legacy format
     */
    public Map<String, String> inlineTestConfig(Map<String, String> submitted) {
        Map<String, String> config = submitted == null
                ? new HashMap<>()
                : decryptSecretValues(new HashMap<>(submitted));
        for (Map.Entry<String, String> entry : config.entrySet()) {
            if (isSecretKey(entry.getKey()) && looksMasked(entry.getValue())) {
                throw new IllegalArgumentException("Channel param [" + entry.getKey()
                        + "] is still the masked placeholder; enter the real value or test a saved channel instead");
            }
        }
        return config;
    }

    private NotifyChannelResp toResp(DeployNotifyChannel channel) {
        return NotifyChannelResp.builder()
                .id(channel.getId())
                .name(channel.getName())
                .type(channel.getType())
                .config(maskedConfig(deserializeConfig(channel.getConfig())))
                .template(channel.getTemplate())
                .receiveAlert(channel.getReceiveAlert())
                .status(channel.getStatus())
                .remark(channel.getRemark())
                .createdAt(channel.getCreatedAt() == null ? null : channel.getCreatedAt().format(FORMATTER))
                .updatedAt(channel.getUpdatedAt() == null ? null : channel.getUpdatedAt().format(FORMATTER))
                .build();
    }
}
