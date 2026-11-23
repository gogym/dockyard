package com.dockyard.server.common;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Container runtime environment detection: whether the platform process runs inside a
 * Docker/K8s container.
 * <p>
 * The "platform local" semantics = the environment hosting the platform backend process:
 * in non-container deployment local = the host machine; after containerized deployment
 * local = inside the container, and host paths must be mounted before they can be probed
 * or built. The detection result feeds UI hints and error guidance when local probing or
 * building fails; the result never changes within the process lifetime.
 */
public final class ContainerDetector {

    private ContainerDetector() {
    }

    /** Container state does not change within the process lifetime, so the result is cached. */
    private static final boolean IN_CONTAINER = detect();

    /**
     * Whether the platform process runs inside a container: /.dockerenv (Docker) or
     * /run/.containerenv (Podman) exists, or /proc/1/cgroup carries a
     * docker/kubepods/containerd marker.
     */
    public static boolean isInContainer() {
        return IN_CONTAINER;
    }

    private static boolean detect() {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")) {
            return false;
        }
        if (new File("/.dockerenv").exists() || new File("/run/.containerenv").exists()) {
            return true;
        }
        File cgroup = new File("/proc/1/cgroup");
        if (!cgroup.canRead()) {
            return false;
        }
        try (Stream<String> lines = Files.lines(cgroup.toPath())) {
            return lines.anyMatch(line -> line.contains("docker")
                    || line.contains("kubepods")
                    || line.contains("containerd"));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Hint text for the local = container environment (shared by the error guidance of
     * failed local toolchain probing/building and UI hints), pointing to the two ways out:
     * mount the host path, or manage the host as an SSH server instead.
     */
    public static String localContainerHint() {
        return "; hint: the platform is currently running inside a container, so local = container"
                + " environment — the host's toolchain paths must be mounted at the same path in"
                + " docker-compose before they can be probed or built; prefer managing the host"
                + " machine as an SSH server";
    }
}
