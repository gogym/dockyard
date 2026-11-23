package com.dockyard.server.domain.dto.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Service × environment deploy config save request (fully replaces the service's environment
 * config).
 */
@Data
public class ServiceEnvSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Service ID must not be empty")
    private Long serviceId;

    @Valid
    @NotEmpty(message = "Environment config must not be empty (to clear it, handle the entries one by one)")
    private List<ServiceEnvItemReq> items;

    @Data
    public static class ServiceEnvItemReq implements Serializable {

        private static final long serialVersionUID = 1L;

        @NotNull(message = "Environment ID must not be empty")
        private Long envId;

        @NotNull(message = "Deploy server must not be empty")
        private Long serverId;

        /**
         * Image tag for this environment (empty = service default tag).
         */
        @Size(max = 64, message = "Version tag must be at most 64 characters")
        @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "Version tag allows only letters, digits, dot, underscore, hyphen")
        private String tag;

        /**
         * Spring profile for this environment (empty = keep the server's .env).
         */
        @Size(max = 32, message = "profile must be at most 32 characters")
        @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "profile allows only letters, digits, dot, underscore, hyphen")
        private String profile;
    }
}
