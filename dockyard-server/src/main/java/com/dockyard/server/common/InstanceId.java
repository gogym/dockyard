package com.dockyard.server.common;

import java.net.InetAddress;
import java.util.UUID;

/**
 * Current running instance identifier: hostname + process id + startup UUID, a singleton
 * constant within the process.
 * <p>
 * The startup UUID is appended because hostname + pid alone cannot distinguish two
 * generations of instances restarted on the same machine: lease ownership and startup
 * reconciliation rely on the identifier to tell "whether the process holding the lease is
 * still this very process". If both generations shared one identifier, the new instance
 * would mistake the lease left behind by the crashed previous generation for its own live
 * lease.
 */
public final class InstanceId {

    /** Never changes within the process lifetime; safe for logging and lease ownership checks. */
    public static final String CURRENT = build();

    private InstanceId() {
    }

    private static String build() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            // Hostname resolution failure must not block startup; ownership checks degrade to the "unknown" prefix
            host = "unknown";
        }
        return host + "#" + ProcessHandle.current().pid() + "#" + UUID.randomUUID();
    }
}
