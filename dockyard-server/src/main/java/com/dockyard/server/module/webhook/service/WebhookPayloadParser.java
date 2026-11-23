package com.dockyard.server.module.webhook.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Git platform webhook payload parser (GitHub / Gitea / GitLab push and tag events)
 */
public final class WebhookPayloadParser {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** ref length cap: same width as t_deploy_task.deploy_tag; tag event ref names are used directly as image tags */
    private static final int MAX_REF_LENGTH = 64;

    /** pusher length cap: trigger_by is only 64 chars and must leave room for the @ref part */
    private static final int MAX_PUSHER_LENGTH = 32;

    private WebhookPayloadParser() {
    }

    /**
     * Parsed push event
     *
     * @param refType branch for branch pushes, tag for tag pushes
     * @param refName branch/tag name (without the refs/ prefix)
     * @param pusher  pusher (best-effort extraction, may be null)
     * @param deleted whether this is a branch/tag deletion event (deletions never trigger deploys)
     */
    public record GitPushEvent(String refType, String refName, String pusher, boolean deleted) {
    }

    /**
     * Parses the payload; non-push/tag events (PR, issue, etc.) return null meaning ignore
     *
     * @param eventHeader event type header (X-GitHub-Event / X-Gitlab-Event / X-Gogs-Event; GitHub/Gitea/GitLab compatible)
     */
    public static GitPushEvent parse(String eventHeader, String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = OBJECT_MAPPER.readTree(payload);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse webhook payload (invalid JSON)");
        }
        String event = eventHeader == null ? "" : eventHeader.trim();

        // GitHub / Gitea (Gogs compatible): X-GitHub-Event / X-Gogs-Event = push
        if ("push".equalsIgnoreCase(event)) {
            return parseRef(root.path("ref").asText(null),
                    extractPusher(root.path("pusher")),
                    root.path("deleted").asBoolean(false) || isZeroSha(root.path("after").asText(null)));
        }
        // GitLab: Push Hook (branch) / Tag Push Hook (tag)
        if ("Push Hook".equalsIgnoreCase(event) || "Tag Push Hook".equalsIgnoreCase(event)) {
            boolean isTag = "Tag Push Hook".equalsIgnoreCase(event);
            String ref = root.path("ref").asText(null);
            GitPushEvent parsed = parseRef(ref,
                    root.path("user_name").asText(null),
                    root.path("after").asText(null) != null
                            && isZeroSha(root.path("after").asText(null)));
            if (parsed == null) {
                return null;
            }
            // GitLab Tag Push Hook ref without a prefix (e.g. "v1.0") is treated as a tag
            if (isTag && "branch".equals(parsed.refType()) && (ref == null || !ref.contains("/"))) {
                return new GitPushEvent("tag", parsed.refName(), parsed.pusher(), parsed.deleted());
            }
            return parsed;
        }
        // Other event types (PR / issue / release etc.) are ignored
        return null;
    }

    /**
     * Parses the ref (refs/heads/x → branch; refs/tags/x → tag; unprefixed treated as branch)
     */
    private static GitPushEvent parseRef(String ref, String pusher, boolean deleted) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String who = sanitize(pusher, MAX_PUSHER_LENGTH);
        if (ref.startsWith("refs/heads/")) {
            return new GitPushEvent("branch", sanitize(ref.substring("refs/heads/".length()), MAX_REF_LENGTH), who, deleted);
        }
        if (ref.startsWith("refs/tags/")) {
            return new GitPushEvent("tag", sanitize(ref.substring("refs/tags/".length()), MAX_REF_LENGTH), who, deleted);
        }
        if (ref.contains("/")) {
            // Other refs/ forms (refs/merge-requests/ etc.) are ignored
            return null;
        }
        return new GitPushEvent("branch", sanitize(ref, MAX_REF_LENGTH), who, deleted);
    }

    /**
     * External input sanitization: control characters could forge log lines (one push could emit
     * arbitrary audit/log records); oversized values throw on insert and turn one push into a 500 -
     * the Git platform only shows delivery failure with no visible cause
     */
    private static String sanitize(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("\\p{Cntrl}", "").trim();
        return cleaned.length() <= maxLength ? cleaned : cleaned.substring(0, maxLength);
    }

    /**
     * GitHub/Gitea pusher object (GitHub: name; Gitea: login/username)
     */
    private static String extractPusher(JsonNode pusher) {
        if (pusher == null || pusher.isMissingNode()) {
            return null;
        }
        if (pusher.hasNonNull("name")) {
            return pusher.get("name").asText();
        }
        if (pusher.hasNonNull("login")) {
            return pusher.get("login").asText();
        }
        if (pusher.hasNonNull("username")) {
            return pusher.get("username").asText();
        }
        return null;
    }

    /**
     * All-zero after SHA = branch/tag deletion (common GitHub/Gitea/GitLab convention)
     */
    private static boolean isZeroSha(String sha) {
        return sha != null && sha.matches("^0+$");
    }
}
