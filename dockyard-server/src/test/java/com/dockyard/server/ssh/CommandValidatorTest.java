package com.dockyard.server.ssh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Command whitelist validation tests (focused on command injection scenarios).
 */
class CommandValidatorTest {

    @Test
    void validTokenShouldPass() {
        assertEquals("v1.2.3_abc-DEF", CommandValidator.checkedToken("v1.2.3_abc-DEF", "tag"));
        assertEquals("prod", CommandValidator.checkedToken("prod", "profile"));
    }

    @Test
    void nullOrBlankTokenShouldPass() {
        assertEquals(null, CommandValidator.checkedToken(null, "tag"));
        CommandValidator.validateToken("  ", "tag");
    }

    @Test
    void tokenWithShellMetacharactersShouldThrow() {
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest; rm -rf /", "tag"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest && cat /etc/passwd", "tag"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest`id`", "tag"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest$(whoami)", "tag"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest | echo hacked", "tag"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest\nrm -rf /", "tag"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateToken("latest -- malicious", "tag"));
    }

    @Test
    void validJvmOptsShouldPass() {
        assertDoesNotThrow(() -> CommandValidator.validateJvmOpts("-Xms1g -Xmx2g -XX:+UseG1GC"));
        assertDoesNotThrow(() -> CommandValidator.validateJvmOpts(null));
        assertDoesNotThrow(() -> CommandValidator.validateJvmOpts(""));
    }

    @Test
    void jvmOptsWithInjectionShouldThrow() {
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateJvmOpts("-Xmx1g; shutdown"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateJvmOpts("-Xmx1g && rm -rf /"));
    }

    @Test
    void validDeployDirShouldPass() {
        assertDoesNotThrow(() -> CommandValidator.validateDeployDir("/home/dockyard"));
        assertDoesNotThrow(() -> CommandValidator.validateDeployDir("/opt/app.v2/deploy_dir-1"));
    }

    @Test
    void invalidDeployDirShouldThrow() {
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateDeployDir("relative/path"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateDeployDir("/tmp && rm -rf /"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateDeployDir(null));
    }

    @Test
    void validUrlShouldPass() {
        assertDoesNotThrow(() -> CommandValidator.validateUrl("http://localhost:6691/actuator/health", "url"));
        assertDoesNotThrow(() -> CommandValidator.validateUrl("https://localhost/health_check", "url"));
        assertDoesNotThrow(() -> CommandValidator.validateUrl(null, "url"));
    }

    @Test
    void urlWithInjectionShouldThrow() {
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateUrl("http://localhost/h && echo pwned", "url"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateUrl("ftp://localhost/health", "url"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateUrl("http://localhost/h?x=1 2", "url"));
    }

    @Test
    void validProxyUrlShouldPass() {
        assertDoesNotThrow(() -> CommandValidator.validateProxyUrl(null, "proxy"));
        assertDoesNotThrow(() -> CommandValidator.validateProxyUrl("  ", "proxy"));
        assertDoesNotThrow(() -> CommandValidator.validateProxyUrl("http://127.0.0.1:7890", "proxy"));
        assertDoesNotThrow(() -> CommandValidator.validateProxyUrl("https://proxy.internal", "proxy"));
        // authenticated proxies are supported on both the git and JGit path, so the rule must accept them
        assertDoesNotThrow(
                () -> CommandValidator.validateProxyUrl("http://user:pass-1.2@proxy.internal:3128", "proxy"));
    }

    /** The value is interpolated into a quoted shell argument, so anything with shell meaning is refused */
    @Test
    void proxyUrlWithInjectionShouldThrow() {
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://evil.example.com; rm -rf /", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://a|b.example.com", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://a$(whoami).example.com", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://a`id`.example.com", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://a&&b.example.com", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://a b.example.com", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://ho\"st.example.com", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://user;p:ass@host.example.com", "proxy"));
        // cmd expands %VAR% even inside double quotes
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://proxy%2.example.com", "proxy"));
    }

    @Test
    void proxyUrlRejectsUnsupportedSchemesAndShapes() {
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("socks5://127.0.0.1:1080", "proxy"));
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("127.0.0.1:7890", "proxy"));
        // a six-digit "port" is not a port
        assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://proxy.internal:123456", "proxy"));
    }

    /** The rejection reason reaches the task log, so it must not echo the proxy password */
    @Test
    void rejectedProxyIsReportedMasked() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> CommandValidator.validateProxyUrl("http://user:secretpass@host;echo", "proxy"));
        assertFalse(failure.getMessage().contains("secretpass"), failure.getMessage());
        assertTrue(failure.getMessage().contains("http://****@host;echo"), failure.getMessage());
    }
}
