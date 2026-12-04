package com.dockyard.server.module.server.service;

import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import org.junit.jupiter.api.Test;

import java.net.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * PlatformProxyResolver: proxy URL parsing (now including optional credentials), the
 * local/private bypass list, and per-target route resolution against the platform-host record.
 */
class PlatformProxyResolverTest {

    @Test
    void parseRejectsBlankAndMalformed() {
        assertNull(PlatformProxyResolver.parse(null));
        assertNull(PlatformProxyResolver.parse(""));
        assertNull(PlatformProxyResolver.parse("   "));
        assertNull(PlatformProxyResolver.parse("socks5://127.0.0.1:1080"));
        assertNull(PlatformProxyResolver.parse("127.0.0.1:7890"));
        assertNull(PlatformProxyResolver.parse("http://"));
    }

    @Test
    void parseHandlesHostPortAndDefaultPorts() {
        PlatformProxyResolver.ProxyEndpoint e = PlatformProxyResolver.parse("http://127.0.0.1:7890");
        assertNotNull(e);
        assertEquals("127.0.0.1", e.host());
        assertEquals(7890, e.port());
        assertNull(e.user());
        assertEquals(443, PlatformProxyResolver.parse("https://proxy.internal").port());
        assertEquals(80, PlatformProxyResolver.parse("http://proxy.internal").port());
    }

    @Test
    void parseExtractsCredentials() {
        PlatformProxyResolver.ProxyEndpoint e = PlatformProxyResolver.parse("http://bob:p%40ss@10.0.0.9:3128");
        assertNotNull(e);
        assertEquals("10.0.0.9", e.host());
        assertEquals(3128, e.port());
        assertEquals("bob", e.user());
        // getUserInfo() returns the decoded form: %40 is a literal '@' in the password
        assertEquals("p@ss", e.pass());
    }

    @Test
    void shouldBypassLocalAndPrivateTargets() {
        assertTrue(PlatformProxyResolver.shouldBypass("localhost"));
        assertTrue(PlatformProxyResolver.shouldBypass("127.0.0.1"));
        assertTrue(PlatformProxyResolver.shouldBypass("10.1.2.3"));
        assertTrue(PlatformProxyResolver.shouldBypass("192.168.0.5"));
        assertTrue(PlatformProxyResolver.shouldBypass("172.20.1.1"));
        assertTrue(PlatformProxyResolver.shouldBypass("registry.internal"));
        assertTrue(PlatformProxyResolver.shouldBypass("svc.cluster.local"));
        assertFalse(PlatformProxyResolver.shouldBypass("github.com"));
        assertFalse(PlatformProxyResolver.shouldBypass("172.40.1.1"));
    }

    @Test
    void routeReturnsNullWhenNoProxyConfigured() {
        DeployServerRepository repo = mock(DeployServerRepository.class);
        when(repo.selectOne(any())).thenReturn(null);
        PlatformProxyResolver resolver = new PlatformProxyResolver(repo);
        assertNull(resolver.route("https://github.com/foo/bar.git"));
    }

    @Test
    void routeAppliesProxyForExternalAndBypassesLocal() {
        DeployServerRepository repo = mock(DeployServerRepository.class);
        DeployServer local = new DeployServer();
        local.setIsLocal(1);
        local.setGitProxy("http://user:pass@proxy.example.com:7890");
        when(repo.selectOne(any())).thenReturn(local);
        PlatformProxyResolver resolver = new PlatformProxyResolver(repo);

        PlatformProxyResolver.ProxyRoute route = resolver.route("https://github.com/foo/bar.git");
        assertNotNull(route);
        assertEquals(Proxy.Type.HTTP, route.proxy().type());
        assertTrue(route.hasAuth());
        // Basic base64("user:pass") == dXNlcjpwYXNz
        assertEquals("Basic dXNlcjpwYXNz", route.preemptiveAuth());

        // A private target must bypass the proxy entirely
        assertNull(resolver.route("http://192.168.1.20:8080/repo.git"));
    }

    @Test
    void routeHasNoAuthHeaderForOpenProxy() {
        DeployServerRepository repo = mock(DeployServerRepository.class);
        DeployServer local = new DeployServer();
        local.setIsLocal(1);
        local.setGitProxy("http://proxy.example.com:7890");
        when(repo.selectOne(any())).thenReturn(local);
        PlatformProxyResolver resolver = new PlatformProxyResolver(repo);

        PlatformProxyResolver.ProxyRoute route = resolver.route("https://gitlab.com/foo/bar.git");
        assertNotNull(route);
        assertFalse(route.hasAuth());
        assertNull(route.preemptiveAuth());
    }
}
