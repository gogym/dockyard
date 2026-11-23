package com.dockyard.server.module.toolchain.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Toolchain remote env-prefix tests: Linux/macOS uses POSIX export, Windows drive-letter paths use cmd set
 */
class ToolchainManagerEnvPrefixTest {

    @Test
    void posixPathUsesExport() {
        StringBuilder prefix = new StringBuilder();
        ToolchainManager.appendEnvPrefix(prefix, "jdk", "/opt/jdk-21");
        assertEquals("export JAVA_HOME='/opt/jdk-21'; export PATH='/opt/jdk-21'/bin:\"$PATH\"; ", prefix.toString());
    }

    @Test
    void otherTypeStillInjectsPathOnPosix() {
        StringBuilder prefix = new StringBuilder();
        ToolchainManager.appendEnvPrefix(prefix, "node", "/usr/local/node-20");
        assertEquals("export PATH='/usr/local/node-20'/bin:\"$PATH\"; ", prefix.toString());
    }

    @Test
    void windowsBackslashPathUsesSet() {
        StringBuilder prefix = new StringBuilder();
        ToolchainManager.appendEnvPrefix(prefix, "jdk", "D:\\tools\\jdk-21");
        assertEquals("set \"JAVA_HOME=D:\\tools\\jdk-21\"&& set \"PATH=D:\\tools\\jdk-21\\bin;%PATH%\"&& ",
                prefix.toString());
    }

    @Test
    void windowsForwardSlashAndTrailingSlashNormalized() {
        StringBuilder prefix = new StringBuilder();
        ToolchainManager.appendEnvPrefix(prefix, "jdk", "D:/tools/jdk-21/");
        assertEquals("set \"JAVA_HOME=D:\\tools\\jdk-21\"&& set \"PATH=D:\\tools\\jdk-21\\bin;%PATH%\"&& ",
                prefix.toString());
    }

    @Test
    void windowsPathWithSpacesStillSetQuoted() {
        StringBuilder prefix = new StringBuilder();
        ToolchainManager.appendEnvPrefix(prefix, "gradle", "C:\\Program Files\\gradle-8.10");
        assertEquals("set \"GRADLE_HOME=C:\\Program Files\\gradle-8.10\"&& "
                        + "set \"PATH=C:\\Program Files\\gradle-8.10\\bin;%PATH%\"&& ",
                prefix.toString());
    }

    @Test
    void windowsOtherTypeStillInjectsPath() {
        StringBuilder prefix = new StringBuilder();
        ToolchainManager.appendEnvPrefix(prefix, "maven", "D:\\tools\\maven-3.9");
        assertEquals("set \"PATH=D:\\tools\\maven-3.9\\bin;%PATH%\"&& ", prefix.toString());
    }
}
