package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Server response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServerResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String name;

    private String host;

    private Integer sshPort;

    private String sshUser;

    /**
     * Auth type: password / private_key
     */
    private String authType;

    /**
     * Role: target-deploy only, builder-build only, both
     */
    private String role;

    /**
     * Built-in local-platform record: 1 yes 0 no (the frontend disables edit/delete/SSH test accordingly)
     */
    private Integer isLocal;

    /**
     * Owning environment ID (empty = not managed by an environment)
     */
    private Long envId;

    /**
     * Owning environment name (for display, empty = not managed by an environment)
     */
    private String envName;

    /**
     * Outbound HTTP(S) proxy of this machine (empty = direct connection)
     */
    private String gitProxy;

    /**
     * Masked credential (e.g. ****** or the private key first line), no plaintext
     */
    private String credentialMasked;

    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    private String createdAt;

    private String updatedAt;
}
