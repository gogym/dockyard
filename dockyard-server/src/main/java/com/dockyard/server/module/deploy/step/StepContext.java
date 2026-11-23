package com.dockyard.server.module.deploy.step;

import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;

/**
 * Step execution context (shared by all steps within one deploy task)
 * <p>
 * Build-type steps run on the "build machine" ({@link #buildRunner()}: the platform-host
 * localRunner when no build machine is configured, otherwise a local or SSH channel to the
 * given build machine); deploy-type steps run on the target server ({@link #remoteRunner()}:
 * an SSH session for remote servers, established lazily on first use; a local executor without
 * SSH when the target is the built-in platform-host record)
 *
 * @param tag     image tag for this deployment (task deployTag)
 * @param profile Spring profile, may be empty
 */
public record StepContext(CommandRunner localRunner, CommandRunner remoteRunner,
                          DeployServer server, DeployService service,
                          DeployTask task, String tag, String profile,
                          CommandRunner buildRunner, DeployServer buildServer) {

    /**
     * Legacy-call constructor: no build machine configured, build steps run on the platform host
     */
    public StepContext(CommandRunner localRunner, CommandRunner remoteRunner,
                       DeployServer server, DeployService service,
                       DeployTask task, String tag, String profile) {
        this(localRunner, remoteRunner, server, service, task, tag, profile, localRunner, null);
    }

    /**
     * Whether a remote build machine is in use (build steps run there over SSH)
     */
    public boolean isRemoteBuild() {
        return buildServer != null;
    }

    /**
     * Build location description (for log display)
     */
    public String buildLocation() {
        if (buildServer == null) {
            return "platform host";
        }
        return "build machine " + buildServer.getName() + " (" + buildServer.getSshUser()
                + "@" + buildServer.getHost() + ":" + buildServer.getSshPort() + ")";
    }
}
