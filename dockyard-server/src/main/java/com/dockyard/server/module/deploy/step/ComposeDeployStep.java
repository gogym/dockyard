package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

/**
 * Compose deploy step: semantics aligned with deploy-from-registry.sh
 * <p>
 * source .env loads environment variables → stop/rm/pull/up -d per task action → injects profile,
 * tagEnvKey, and task-level JVM options
 * <p>
 * With skipPull=true the update action skips docker compose pull: the image was pushed straight to
 * the target server by image_transfer (bypassing the registry), so pull would fail with no such
 * version in the registry
 * <p>
 * With profileEnvFile=true and a non-blank profile, the step layers {@code .env.<profile>} on top of
 * the base {@code .env} (Spring-style: profile overrides same-named keys, everything else is
 * inherited). The overlay file must exist on the target server; a missing {@code .env.<profile>}
 * aborts the step rather than silently falling back to the base config
 */
@Component
public class ComposeDeployStep extends AbstractStepExecutor {

    public ComposeDeployStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "compose_deploy";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String deployDir = resolvePath(config.strOrNull("deployDir"), ctx, "deploy directory");
        String svc = ctx.service().getName();
        boolean profileEnvFile = config.bool("profileEnvFile", false);
        String prefix = buildCommandPrefix(ctx, deployDir, profileEnvFile);
        boolean skipPull = config.bool("skipPull", false);
        ensureDeployDir(ctx, deployDir);
        announceJvmOpts(ctx, sink);

        switch (ctx.task().getAction()) {
            case "update" -> {
                runRemote(ctx, sink,
                        prefix + " && (docker compose stop " + svc + " || true) && (docker compose rm -f " + svc + " || true)",
                        null);
                if (skipPull) {
                    sink.append(">>> Skip-pull enabled, starting directly from the target server's local image");
                } else {
                    runRemote(ctx, sink, prefix + " && docker compose pull " + svc, null);
                }
                runRemote(ctx, sink, prefix + " && docker compose up -d " + svc, null);
            }
            case "restart" -> runRemote(ctx, sink,
                    prefix + " && docker compose restart " + svc, null);
            case "stop" -> runRemote(ctx, sink,
                    prefix + " && docker compose stop " + svc, null);
            case "start" -> runRemote(ctx, sink,
                    prefix + " && docker compose up -d " + svc, null);
            default -> throw new IllegalArgumentException("Unsupported action: " + ctx.task().getAction());
        }
    }

    /**
     * Pre-checks deploy directory existence: this step only cds into the directory to run compose
     * commands, it never creates one. A missing directory yields an actionable error (a raw shell
     * cd failure is opaque). In standard pipelines the deploy_files step has already created the
     * directory, so reaching here means the pipeline lacks that step or the directory was deleted
     */
    private void ensureDeployDir(StepContext ctx, String deployDir) throws Exception {
        int exit = ctx.remoteRunner().run("test -d " + LocalShell.quote(deployDir), line -> { });
        if (exit != 0) {
            throw new IllegalStateException("Deploy directory does not exist: " + deployDir
                    + ". compose_deploy expects docker-compose.yml and .env inside: "
                    + "if files are shipped by the platform, add a deploy_files step to the pipeline (it creates the directory); "
                    + "if maintained manually, create the directory and place the files on the target machine first");
        }
    }

    /**
     * Builds the command prefix: cd deploy dir && source .env (plus the profile overlay when
     * enabled) && inject profile/tag variables
     * <p>
     * When {@code profileEnvFile} is on and a profile is set, {@code .env.<profile>} is sourced after
     * the base {@code .env} so its keys win (later source overrides earlier ones; both land in the
     * shell env, which outranks compose's own {@code .env} for interpolation). The overlay is guarded
     * by {@code test -f}: a missing file exits non-zero and fails the step instead of quietly running
     * with only the base config. {@code checkedToken} above already restricts the profile to
     * {@code [a-zA-Z0-9._-]+}, so it is safe to interpolate into the file name.
     */
    private String buildCommandPrefix(StepContext ctx, String deployDir, boolean profileEnvFile) {
        CommandValidator.checkedToken(ctx.tag(), "image tag");
        CommandValidator.checkedToken(ctx.profile(), "profile");
        boolean useProfileEnv = profileEnvFile && ctx.profile() != null && !ctx.profile().isBlank();
        StringBuilder sb = new StringBuilder("cd ").append(LocalShell.quote(deployDir))
                .append(" && set -a && . ./.env");
        if (useProfileEnv) {
            String overlay = ".env." + ctx.profile();
            sb.append(" && ( test -f ./").append(overlay)
                    .append(" || { echo 'profile env file ./").append(overlay)
                    .append(" not found on target server'; exit 43; } )")
                    .append(" && . ./").append(overlay);
        }
        sb.append(" && set +a");
        if (ctx.profile() != null && !ctx.profile().isBlank()) {
            sb.append(" && export SPRING_PROFILES_ACTIVE=").append(ctx.profile());
        }
        appendJvmOpts(sb, ctx);
        String tagEnvKey = ctx.service().getTagEnvKey();
        if (tagEnvKey != null && !tagEnvKey.isBlank() && ctx.tag() != null && !ctx.tag().isBlank()) {
            // The service-configured variable name is whitelist-validated as well to prevent injection
            if (!tagEnvKey.matches("^[A-Z][A-Z0-9_]*$")) {
                throw new IllegalArgumentException("Invalid tag variable name: " + tagEnvKey);
            }
            sb.append(" && export ").append(tagEnvKey).append("=").append(ctx.tag());
        }
        return sb.toString();
    }

    /**
     * Task-level JVM options are exported as JAVA_TOOL_OPTIONS (recognized by the JVM itself, no
     * image entrypoint cooperation needed); same convention as the tag variable: the compose file
     * must reference ${JAVA_TOOL_OPTIONS} for it to reach the container
     */
    private void appendJvmOpts(StringBuilder sb, StepContext ctx) {
        String jvmOpts = jvmOpts(ctx);
        if (jvmOpts == null) {
            return;
        }
        // Legacy tasks may predate the tightened request DTO charset; re-check at execution time to block injection
        CommandValidator.validateJvmOpts(jvmOpts);
        sb.append(" && export JAVA_TOOL_OPTIONS=").append(LocalShell.posixQuote(jvmOpts));
    }

    /**
     * Announces the injected JVM options and logs the "no effect unless compose references it"
     * caveat, avoiding silent config loss
     */
    private void announceJvmOpts(StepContext ctx, TaskLogSink sink) {
        String jvmOpts = jvmOpts(ctx);
        if (jvmOpts == null) {
            return;
        }
        sink.append(">>> JVM options JAVA_TOOL_OPTIONS=" + jvmOpts
                + " (docker-compose.yml must reference it: environment: - JAVA_TOOL_OPTIONS=${JAVA_TOOL_OPTIONS:-})");
    }

    private String jvmOpts(StepContext ctx) {
        String jvmOpts = ctx.task().getJvmOpts();
        return jvmOpts == null || jvmOpts.isBlank() ? null : jvmOpts.trim();
    }
}
