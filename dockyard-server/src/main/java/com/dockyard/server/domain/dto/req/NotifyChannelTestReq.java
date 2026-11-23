package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;
import java.util.Map;

/**
 * Notification channel test request: saved channels are tested by ID; unsaved ones under
 * editing are tested by type + config.
 */
@Data
public class NotifyChannelTestReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Channel ID (saved channels; takes precedence over explicit config).
     */
    private Long id;

    /**
     * Channel type (required when unsaved).
     */
    private String type;

    /**
     * Channel config (required when unsaved).
     */
    private Map<String, String> config;

    /**
     * Message template (empty = default success template).
     */
    private String template;
}
