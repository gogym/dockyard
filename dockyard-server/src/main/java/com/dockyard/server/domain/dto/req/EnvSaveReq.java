package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Environment save request (create/update; freeze window and release window are submitted
 * together with the save).
 */
@Data
public class EnvSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Environment ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Environment code must not be empty")
    @Size(max = 32, message = "Environment code must be at most 32 characters")
    @Pattern(regexp = "^[a-z][a-z0-9-]*$", message = "Environment code must start with a lowercase letter and contain only lowercase letters, digits and hyphens")
    private String code;

    @NotBlank(message = "Environment name must not be empty")
    @Size(max = 64, message = "Environment name must be at most 64 characters")
    private String name;

    private Integer sortOrder;

    /**
     * Promotion source environment ID (empty = can be released directly).
     */
    private Long promoteFrom;

    /**
     * Whether deploys to this environment require mandatory approval: 1-yes, 0-no.
     */
    private Integer requireApproval;

    /**
     * Release window switch: 1-enabled, 0-off.
     */
    private Integer windowEnabled;

    /**
     * Window start (HH:mm:ss).
     */
    @Pattern(regexp = "^$|^([01]\\d|2[0-3]):[0-5]\\d(:[0-5]\\d)?$", message = "Window start time must be HH:mm or HH:mm:ss")
    private String windowStart;

    /**
     * Window end (HH:mm:ss).
     */
    @Pattern(regexp = "^$|^([01]\\d|2[0-3]):[0-5]\\d(:[0-5]\\d)?$", message = "Window end time must be HH:mm or HH:mm:ss")
    private String windowEnd;

    /**
     * Window effective days (1-Mon ... 7-Sun, comma-separated, empty = every day).
     */
    @Pattern(regexp = "^$|^[1-7](,[1-7])*$", message = "Effective days must be a comma-separated combination of 1-7")
    private String windowDays;

    /**
     * Freeze period: 1-frozen (new releases blocked), 0-normal.
     */
    private Integer frozen;

    /**
     * Freeze reason.
     */
    @Size(max = 255, message = "Freeze reason must be at most 255 characters")
    private String frozenReason;

    /**
     * Auto-unfreeze time (epoch milliseconds, empty = manual unfreeze).
     */
    private Long freezeUntil;
}
