package com.dockyard.server.module.webhook.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Webhook payload parsing tests (GitHub / Gitea / GitLab)
 */
class WebhookPayloadParserTest {

    @Test
    void githubPushEventShouldParseBranch() {
        String payload = """
                {"ref":"refs/heads/main","after":"abc123","deleted":false,
                 "pusher":{"name":"alice"}}""";
        WebhookPayloadParser.GitPushEvent event = WebhookPayloadParser.parse("push", payload);

        assertEquals("branch", event.refType());
        assertEquals("main", event.refName());
        assertEquals("alice", event.pusher());
        assertFalse(event.deleted());
    }

    @Test
    void githubTagPushShouldParseTag() {
        String payload = """
                {"ref":"refs/tags/v1.2.0","after":"abc123","deleted":false,
                 "pusher":{"name":"bob"}}""";
        WebhookPayloadParser.GitPushEvent event = WebhookPayloadParser.parse("push", payload);

        assertEquals("tag", event.refType());
        assertEquals("v1.2.0", event.refName());
    }

    @Test
    void zeroAfterShaMeansDeleted() {
        String payload = """
                {"ref":"refs/heads/feature-x","after":"0000000000000000000000000000000000000000",
                 "deleted":false,"pusher":{"name":"alice"}}""";
        WebhookPayloadParser.GitPushEvent event = WebhookPayloadParser.parse("push", payload);

        assertTrue(event.deleted());
    }

    @Test
    void gitlabPushHookShouldParseBranch() {
        String payload = """
                {"ref":"refs/heads/master","after":"def456","user_name":"carol"}""";
        WebhookPayloadParser.GitPushEvent event = WebhookPayloadParser.parse("Push Hook", payload);

        assertEquals("branch", event.refType());
        assertEquals("master", event.refName());
        assertEquals("carol", event.pusher());
        assertFalse(event.deleted());
    }

    @Test
    void gitlabTagPushHookShouldParseTag() {
        String payload = """
                {"ref":"refs/tags/v2.0.0","after":"def456","user_name":"carol"}""";
        WebhookPayloadParser.GitPushEvent event = WebhookPayloadParser.parse("Tag Push Hook", payload);

        assertEquals("tag", event.refType());
        assertEquals("v2.0.0", event.refName());
    }

    @Test
    void nonPushEventShouldReturnNull() {
        assertNull(WebhookPayloadParser.parse("pull_request", "{\"action\":\"opened\"}"));
        assertNull(WebhookPayloadParser.parse("issues", "{\"action\":\"opened\"}"));
        assertNull(WebhookPayloadParser.parse("Push Hook", "{}"));
        assertNull(WebhookPayloadParser.parse("push", null));
    }

    @Test
    void mergeRequestRefShouldBeIgnored() {
        String payload = """
                {"ref":"refs/merge-requests/1/head","after":"abc","deleted":false}""";
        assertNull(WebhookPayloadParser.parse("push", payload));
    }

    @Test
    void invalidJsonShouldThrow() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> WebhookPayloadParser.parse("push", "not-json"));
    }
}
