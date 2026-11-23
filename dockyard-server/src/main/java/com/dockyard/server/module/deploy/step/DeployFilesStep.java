package com.dockyard.server.module.deploy.step;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.domain.dto.req.DeployFileDef;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Deploy files step (type=deploy_files): writes the step's bundled deploy files (docker-compose.yml,
 * .env, scripts, etc.) to the target server's deploy directory via SFTP, replacing manual copying
 * of the deploy directory.
 * <p>
 * Files are stored with the step config (config.files), so each step can ship different files;
 * legacy services still fall back to service-level deployFiles. Relative paths are whitelist-validated
 * to prevent escaping the deploy directory (absolute paths and ../ traversal are rejected)
 */
@Component
public class DeployFilesStep extends AbstractStepExecutor {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public DeployFilesStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "deploy_files";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String deployDir = config.strOrNull("deployDir") != null
                ? resolvePath(config.strOrNull("deployDir"), ctx, "deploy directory")
                : resolvePath(ctx.service().getDeployDir(), ctx, "deploy directory");

        // Prefer the step's own files (each step can ship different files); legacy services fall back to service-level config
        List<DeployFileDef> files = parseStepFiles(step.getConfig().get("files"));
        String source = "step config";
        if (files.isEmpty()) {
            files = parseServiceFiles(ctx.service().getDeployFiles());
            source = "service config (legacy)";
        }
        if (files.isEmpty()) {
            throw new IllegalArgumentException("Step [" + step.getName()
                    + "] has no deploy files configured; add deploy files or import local files in this step");
        }

        sink.append(">>> Ship deploy files to target server " + deployDir + " (" + files.size() + " files, source: " + source + ")");
        for (DeployFileDef file : files) {
            if (file == null) {
                throw new IllegalArgumentException("Step [" + step.getName() + "] contains an empty deploy file definition; re-save the service");
            }
            file.validate();
            String relativePath = file.getPath().trim();
            // Relative path already validated for traversal; run the absolute-path rule once more as a backstop
            String remotePath = deployDir + "/" + relativePath;
            CommandValidator.validateDeployDir(remotePath);
            byte[] content = file.getContent().getBytes(StandardCharsets.UTF_8);
            if (ctx.remoteRunner() instanceof SshCommandRunner ssh) {
                ssh.uploadFile(remotePath, content);
            } else {
                // Target = platform host: no SFTP, write local files directly (creating parent dirs when missing)
                Path localPath = Path.of(remotePath);
                if (localPath.getParent() != null) {
                    Files.createDirectories(localPath.getParent());
                }
                Files.write(localPath, content);
            }
            runRemote(ctx, sink, "chmod " + file.effectiveMode() + " " + LocalShell.posixQuote(remotePath), null);
            sink.append("    Written " + remotePath + " (" + content.length + " bytes, mode "
                    + file.effectiveMode() + ")");
        }
    }

    /**
     * Parses deploy files from the step config (config.files, Jackson-deserialized into DeployFileDef list)
     */
    private List<DeployFileDef> parseStepFiles(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?>)) {
            throw new IllegalArgumentException("Deploy files config must be an array; re-save the service");
        }
        try {
            List<DeployFileDef> files = objectMapper.convertValue(raw, new TypeReference<List<DeployFileDef>>() { });
            return files == null ? List.of() : files;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse step deploy files config; re-save the service", e);
        }
    }

    /**
     * Parses service-level deploy files JSON (legacy compat; parse failure aborts the task as corrupted config)
     */
    private List<DeployFileDef> parseServiceFiles(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<DeployFileDef>>() { });
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse service deploy files config; re-save the service", e);
        }
    }
}
