package com.dockyard.server.module.toolchain.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Toolchain remote probe command construction tests: Linux/macOS uses POSIX syntax, Windows drive-letter
 * paths use cmd syntax; and locks in the version-argument style per type
 */
class ToolchainProbeTest {

    private static final String[] JAVA = {"java", "-version"};
    private static final String[] MAVEN = {"mvn", "-version"};

    @Test
    void linuxPathUsesPosixCommand() {
        String command = ToolchainProbe.buildRemoteCommand(JAVA, "/opt/jdk-21");
        assertEquals("'/opt/jdk-21/bin/java' -version 2>&1", command);
    }

    @Test
    void macPathUsesPosixCommand() {
        String command = ToolchainProbe.buildRemoteCommand(MAVEN, "/usr/local/apache-maven-3.9.6");
        assertEquals("'/usr/local/apache-maven-3.9.6/bin/mvn' -version 2>&1", command);
    }

    @Test
    void windowsBackslashPathUsesCmdCommand() {
        String command = ToolchainProbe.buildRemoteCommand(JAVA, "D:\\tools\\jdk-21");
        assertEquals("cmd /c \"\"D:\\tools\\jdk-21\\bin\\java\" -version 2>&1\"", command);
    }

    @Test
    void windowsForwardSlashPathNormalized() {
        // Forward-slash Windows paths and trailing slashes are normalized to backslash form
        String command = ToolchainProbe.buildRemoteCommand(JAVA, "D:/tools/jdk-21/");
        assertEquals("cmd /c \"\"D:\\tools\\jdk-21\\bin\\java\" -version 2>&1\"", command);
    }

    @Test
    void windowsPathWithSpacesStillQuoted() {
        String command = ToolchainProbe.buildRemoteCommand(JAVA, "C:\\Program Files\\Java\\jdk-21");
        assertTrue(command.startsWith("cmd /c \"\"C:\\Program Files\\Java\\jdk-21\\bin\\java\" -version 2>&1\""));
    }

    @Test
    void nodeProbeUsesDoubleDashVersion() {
        // node rejects -version (bad option, exit code 9); sharing jdk/maven's single-dash style
        // would make Node toolchain probing fail forever
        assertEquals("--version", ToolchainProbe.versionArgOf("node"));
        assertEquals("--version", ToolchainProbe.versionArgOf("gradle"));
    }

    @Test
    void jdkAndMavenProbeKeepSingleDashVersion() {
        assertEquals("-version", ToolchainProbe.versionArgOf("jdk"));
        assertEquals("-version", ToolchainProbe.versionArgOf("maven"));
    }
}
