package com.dockyard.server.domain.dto.resp;

import com.dockyard.server.domain.dto.req.DeployFileDef;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * Configuration import/export bundle (services/servers/toolchains/credentials).
 * <p>
 * Security contract: the export is sanitized data — it contains no server SSH credentials,
 * credential secrets, encrypted sensitive fields in pipeline steps ({@code enc:} prefix),
 * notification channel secrets/email passwords, or webhook tokens. After import, an
 * administrator must re-enter the related secrets.
 * <p>
 * Cross-environment portability: machine references of servers/toolchains/services are
 * always expressed as server names, and IDs are re-resolved by name at import.
 */
@Data
public class ConfigBundle implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Bundle structure version.
     */
    private Integer version = 1;

    /**
     * Export time.
     */
    private String exportedAt;

    private List<ServerNode> servers;

    private List<ServiceNode> services;

    private List<ToolchainNode> toolchains;

    private List<CredentialNode> credentials;

    /**
     * Server node (without SSH credential ciphertext).
     */
    @Data
    public static class ServerNode implements Serializable {
        private static final long serialVersionUID = 1L;
        private String name;
        private String host;
        private Integer sshPort;
        private String sshUser;
        private String authType;
        private String role;
        /** Machine outbound proxy; export strips any userinfo so the bundle stays secret-free */
        private String gitProxy;
        private String remark;
        private Integer status;
    }

    /**
     * Service node (machine references by name; sensitive fields sanitized).
     */
    @Data
    public static class ServiceNode implements Serializable {
        private static final long serialVersionUID = 1L;
        private String name;
        private String displayName;
        private String deployType;
        private String serviceType;
        private String deployDir;
        private String defaultTag;
        private String tagEnvKey;
        private String scriptCommands;
        /**
         * Pipeline steps: {@code enc:} ciphertext is always blanked on export; the importer
         * must re-enter secrets or switch to credential-store references, otherwise the
         * service will be rejected at step validation.
         */
        private List<PipelineStepDef> pipelineSteps;
        private Map<String, String> variables;
        private List<DeployFileDef> deployFiles;
        private String defaultServerName;
        private String buildServerName;
        private String webhookBranch;
        private Integer webhookEnabled;
        private String cronExpression;
        private Integer cronEnabled;
        private Integer notifySuccess;
        private Integer approvalRequired;
        private Integer cleanWorkspace;
        private Integer autoRollback;
        private Integer sortOrder;
        private String remark;
        private Integer status;
    }

    /**
     * Toolchain node (owning build machine by name).
     */
    @Data
    public static class ToolchainNode implements Serializable {
        private static final long serialVersionUID = 1L;
        private String name;
        private String type;
        private String serverName;
        private String homePath;
        private String version;
        private String remark;
        private Integer status;
    }

    /**
     * Credential node (without secret ciphertext).
     */
    @Data
    public static class CredentialNode implements Serializable {
        private static final long serialVersionUID = 1L;
        private String name;
        private String type;
        private String username;
        private String remark;
        private Integer status;
    }
}
