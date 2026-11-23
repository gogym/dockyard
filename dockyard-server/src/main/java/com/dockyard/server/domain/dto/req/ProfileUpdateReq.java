package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Profile update request (self-service for the currently logged-in user).
 */
@Data
public class ProfileUpdateReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "Nickname must not be empty")
    @Size(max = 64, message = "Nickname must be at most 64 characters")
    private String nickname;
}
