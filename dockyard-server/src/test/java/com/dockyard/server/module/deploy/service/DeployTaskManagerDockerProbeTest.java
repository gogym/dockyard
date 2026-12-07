package com.dockyard.server.module.deploy.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Preflight Docker/Compose wording tests: the probe clauses keep the no-double-quote invariant and the
 * failure text separates the causes the old single line blended together. Pure logic, no probe session involved
 */
class DeployTaskManagerDockerProbeTest {

    /** Git Bash (MSYS bash.exe) mis-parses {@code $(...)} inside double quotes when args come from ProcessBuilder */
    @Test
    void probeClausesMustNotContainDoubleQuotes() {
        assertFalse(DeployTaskManager.DOCKER_PROBE_CLAUSE.contains("\""),
                DeployTaskManager.DOCKER_PROBE_CLAUSE);
        assertFalse(DeployTaskManager.COMPOSE_PROBE_CLAUSE.contains("\""),
                DeployTaskManager.COMPOSE_PROBE_CLAUSE);
    }

    /** The three keys are what the verdict reads; a renamed key would silently degrade every hint to "no error text" */
    @Test
    void probeClausesMustEmitTheKeysTheVerdictReads() {
        assertTrue(DeployTaskManager.DOCKER_PROBE_CLAUSE.contains("docker_cli="),
                DeployTaskManager.DOCKER_PROBE_CLAUSE);
        assertTrue(DeployTaskManager.DOCKER_PROBE_CLAUSE.contains("s/^/docker=/"),
                DeployTaskManager.DOCKER_PROBE_CLAUSE);
        assertTrue(DeployTaskManager.DOCKER_PROBE_CLAUSE.contains("s/^/docker_err=/"),
                DeployTaskManager.DOCKER_PROBE_CLAUSE);
        assertTrue(DeployTaskManager.COMPOSE_PROBE_CLAUSE.contains("s/^/compose=/"),
                DeployTaskManager.COMPOSE_PROBE_CLAUSE);
        assertTrue(DeployTaskManager.COMPOSE_PROBE_CLAUSE.contains("s/^/compose_err=/"),
                DeployTaskManager.COMPOSE_PROBE_CLAUSE);
    }

    /** stderr must survive on its own: {@code 2>&1 >/dev/null} redirects stderr before stdout goes to the sink */
    @Test
    void errorCaptureMustRedirectStderrBeforeStdoutIsDiscarded() {
        assertTrue(DeployTaskManager.DOCKER_PROBE_CLAUSE.contains("docker info 2>&1 >/dev/null"),
                DeployTaskManager.DOCKER_PROBE_CLAUSE);
        assertTrue(DeployTaskManager.COMPOSE_PROBE_CLAUSE.contains("docker compose version 2>&1 >/dev/null"),
                DeployTaskManager.COMPOSE_PROBE_CLAUSE);
    }

    /** A machine without the CLI must not be described as a daemon problem */
    @Test
    void missingCliIsReportedAsCli() {
        String message = DeployTaskManager.dockerDownMessage("missing", null, "ubuntu");

        assertTrue(message.contains("SSH user ubuntu"), message);
        assertTrue(message.contains("Docker CLI not found"), message);
        assertFalse(message.contains("docker.sock"), message);
    }

    /** The reported case: CLI fine, socket not openable - the fix is group membership, not a reinstall */
    @Test
    void permissionDeniedNamesTheUserAndTheGroupCommand() {
        String message = DeployTaskManager.dockerDownMessage("ok",
                "permission denied while trying to connect to the Docker daemon socket at unix:///var/run/docker.sock",
                "ubuntu");

        assertTrue(message.contains("SSH user ubuntu"), message);
        assertTrue(message.contains("sudo usermod -aG docker ubuntu"), message);
        assertTrue(message.contains("needs no restart"), message);
    }

    /** The platform host has no SSH user to name, so the hint must not print "null" */
    @Test
    void permissionDeniedWithoutKnownUserFallsBackToGenericWording() {
        String message = DeployTaskManager.dockerDownMessage("ok", "permission denied", null);

        assertTrue(message.contains("the run user"), message);
        assertTrue(message.contains("sudo usermod -aG docker <ssh user>"), message);
    }

    /** Daemon stopped and rootless Docker share one branch, because both surface as "cannot connect" */
    @Test
    void cannotConnectSuggestsStartingTheDaemonAndRootlessHost() {
        String message = DeployTaskManager.dockerDownMessage("ok",
                "Cannot connect to the Docker daemon at unix:///var/run/docker.sock. Is the docker daemon running?",
                "root");

        assertTrue(message.contains("systemctl start docker"), message);
        assertTrue(message.contains("DOCKER_HOST"), message);
    }

    /** Nothing captured (older docker, or output on stdout): say so instead of inventing a cause */
    @Test
    void blankErrorIsNotGuessedAt() {
        assertTrue(DeployTaskManager.dockerDownMessage("ok", "   ", "ubuntu")
                .contains("produced no error text"));
    }

    /** Unknown failures quote the original line, which is the only clue the operator has */
    @Test
    void unknownErrorIsQuotedVerbatim() {
        String message = DeployTaskManager.dockerDownMessage("ok",
                "error during connect: Get \"http://docker.example.com/v1.51/info\": EOF", "ubuntu");

        assertTrue(message.contains("EOF"), message);
    }

    /** A missing CLI explains the compose failure too; blaming the plugin would send the user the wrong way */
    @Test
    void composeMissingCliIsNotBlamedOnThePlugin() {
        assertTrue(DeployTaskManager.composeDownMessage(
                "bash: line 1: docker: command not found", "missing")
                .contains("Docker CLI not found"));
    }

    @Test
    void composePluginAbsentPointsToThePackage() {
        String message = DeployTaskManager.composeDownMessage(
                "docker: 'compose' is not a docker command.", "ok");

        assertTrue(message.contains("docker-compose-plugin"), message);
        assertTrue(message.contains("v1"), message);
    }

    @Test
    void composeBlankAndUnknownErrorsStayHonest() {
        assertTrue(DeployTaskManager.composeDownMessage(null, "ok").contains("produced no error text"));
        assertTrue(DeployTaskManager.composeDownMessage("some plugin crash", "ok").contains("some plugin crash"));
    }
}
