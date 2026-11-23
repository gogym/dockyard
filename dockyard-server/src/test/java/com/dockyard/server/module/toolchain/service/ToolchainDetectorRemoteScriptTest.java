package com.dockyard.server.module.toolchain.service;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Build-machine POSIX scan-script tests: lock in the fallback means against "works in a terminal but not
 * detected", preventing later changes from regressing env recovery back to direct source (which the
 * profile's set -u/exit would break mid-scan)
 */
class ToolchainDetectorRemoteScriptTest {

    private static String script() throws Exception {
        Field field = ToolchainDetector.class.getDeclaredField("REMOTE_SCAN_SCRIPT");
        field.setAccessible(true);
        return (String) field.get(null);
    }

    @Test
    void envRecoveryRunsInIsolatedSubshell() throws Exception {
        String script = script();
        // Only an interactive login shell can pick up the JAVA_HOME/PATH written after the "return unless interactive" guard
        assertTrue(script.contains("bash -l -i -c \"$ENV_DUMP\""));
        assertTrue(script.contains("bash -i -c \"$ENV_DUMP\""));
        assertTrue(script.contains("bash -c \"$ENV_DUMP\""));
        assertTrue(script.contains("sh -c \"$ENV_DUMP\""));
        // An exit in the profile ends the subshell early, but the EXIT trap still carries out the accumulated env
        assertTrue(script.contains("trap \"__env_dump\" EXIT"));
        // The subshell's stdin points to /dev/null: a read in the profile must not hang the probe
        assertTrue(script.contains("</dev/null"));
        // The old top-level direct-source style must not regress
        for (String line : script.split("\n")) {
            String trimmed = line.trim();
            assertFalse(trimmed.startsWith("[ -f /etc/profile ] && . /etc/profile"), "no more direct source: " + trimmed);
        }
    }

    @Test
    void unboundVarAndNoGlobProtectionsComeBeforeAnyExpansion() throws Exception {
        String script = script();
        int guard = script.indexOf("set +f +u +e");
        assertTrue(guard >= 0, "missing the set +f +u +e guard");
        assertTrue(guard < script.indexOf("ENV_DUMP="), "the guard must come before any variable expansion");
        assertTrue(script.indexOf("${JAVA_HOME:-}") > 0, "value probes should use the ${VAR:-} form");
    }

    @Test
    void restoredPathWinsOverMinimalSshPath() throws Exception {
        // The recovered PATH goes first: the java install dir used in a terminal must not be
        // stolen by the /usr/bin same-name symlink in the minimal PATH
        assertTrue(script().contains("PATH=\"$__pa:$PATH\""));
    }

    @Test
    void injectedJavaHomeNotOverwrittenByProfile() throws Exception {
        // The envPrefix-injected JAVA_HOME (a registered JDK toolchain) takes precedence over the subshell recovery result
        assertTrue(script().contains("[ -n \"$JAVA_HOME\" ] || [ -z \"$__jh\" ] || JAVA_HOME=\"$__jh\""));
    }

    @Test
    void everyTypeFallsBackToGenericDirectories() throws Exception {
        String script = script();
        List<String> probes = script.lines().filter(line -> line.startsWith("probe ")).toList();
        assertTrue(probes.size() >= 4, "each of the four toolchain types should have a probe line");
        for (String probe : probes) {
            assertTrue(probe.contains("\"$(binhome"), "every type must reverse-resolve from PATH: " + probe);
            // Custom layout fallback: first-level subdirectories are not filtered by name
            assertTrue(probe.contains("/opt/*") && probe.contains("/usr/local/*"), "missing the generic-directory fallback: " + probe);
        }
    }

    @Test
    void nodeProbeUsesDoubleDashVersion() throws Exception {
        String script = script();
        assertTrue(script.contains("probe node node --version"));
        assertFalse(script.contains("probe node node -version"));
    }

    @Test
    void protocolLinesAreTheOnlyOutputContract() throws Exception {
        String script = script();
        assertTrue(script.contains("echo \"F|$t|$d\""));
        assertTrue(script.contains("echo \"V|$t|$d|$line\""));
        // A failed probe command must not backfill a version line: error text must not be taken as a version number
        assertTrue(script.contains("[ $rc -ne 0 ] && continue"));
    }
}
