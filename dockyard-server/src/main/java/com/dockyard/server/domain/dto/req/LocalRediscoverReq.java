package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Platform local machine re-detection request: refreshes the host and probe remark of the
 * local record after environment changes (migration / IP change).
 */
@Data
public class LocalRediscoverReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Server id must not be empty")
    private Long id;

    /**
     * New local address: chosen by the user from re-detection candidates (127.0.0.1 + intranet IPv4).
     */
    @NotBlank(message = "Local address must not be empty")
    @Size(max = 128, message = "Local address must be at most 128 characters")
    private String host;
}
