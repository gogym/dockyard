package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Credential response (without plaintext)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CredentialResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String name;

    private String type;

    private String username;

    /**
     * Masked secret (plaintext is never returned)
     */
    private String secretMasked;

    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    private String createdAt;

    private String updatedAt;
}
