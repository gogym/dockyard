package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Target server entity
 */
@Data
@TableName("t_deploy_server")
public class DeployServer implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Server name (unique)
     */
    private String name;

    /**
     * Server address (IP or domain)
     */
    private String host;

    /**
     * SSH port
     */
    private Integer sshPort;

    /**
     * SSH username
     */
    private String sshUser;

    /**
     * Auth type: password-password, private_key-private key
     */
    private String authType;

    /**
     * Credential ciphertext (AES-encrypted password or private key)
     */
    private String credential;

    /**
     * Role: target-deploy only, builder-build only, both (empty treated as target for legacy data)
     */
    private String role;

    /**
     * Built-in local-platform record: 1 yes 0 no (system built-in, cannot be edited/deleted;
     * build steps execute directly on the local machine)
     */
    private Integer isLocal;

    /**
     * Owning environment ID (NULL = not managed by an environment, keeps current behavior)
     * <p>
     * {@code ALWAYS} for the same reason as {@link #gitProxy}: "unassign from the environment" is submitted
     * as a null envId, and the default NOT_NULL strategy would skip the column so the machine stays in its
     * old group. Import overwrite must re-state the current value (config bundles never carry envId)
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long envId;

    /**
     * Outbound HTTP(S) proxy of this machine ({@code http://host:port}, optionally with credentials
     * {@code http://user:pass@host:port}): source checkout on a build machine passes it as
     * {@code git -c http.proxy=...}; the platform-host record additionally drives in-process repo
     * browsing (JGit) and notification webhooks, applied per connection by PlatformProxyResolver.
     * Empty = direct connection
     * <p>
     * {@code ALWAYS} rather than the default {@code NOT_NULL} because "clear the proxy" is persisted as a
     * null field: the default strategy drops null fields from the UPDATE SET clause entirely, so a cleared
     * proxy would silently keep the previous address in the row (and keep being applied to git/JGit)
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String gitProxy;

    /**
     * Remark
     */
    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
