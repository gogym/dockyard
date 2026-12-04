package com.dockyard.server.module.repo.service;

import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.module.credential.service.CredentialResolver;
import com.dockyard.server.module.server.service.PlatformProxyResolver;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.ssh.CredentialCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Branch/tag listing cache: opening the deploy dialog used to trigger a fresh ls-remote round trip every
 * single time, so a slow remote turned into a slow dialog on repeat
 */
class GitRepoServiceRefsCacheTest {

    private static final long SERVICE_A = 7L;
    private static final long SERVICE_B = 8L;
    private static final String PIPELINE =
            "[{\"type\":\"git_checkout\",\"name\":\"checkout\",\"config\":{"
                    + "\"repoUrl\":\"https://github.com/dockyard/demo.git\",\"branch\":\"main\"}}]";

    private GitRepoService service;
    private Map<String, Object> remoteRefs;

    @BeforeEach
    void setUp() {
        DeployServiceRepository serviceRepository = mock(DeployServiceRepository.class);
        when(serviceRepository.selectById(SERVICE_A)).thenReturn(ownedService(SERVICE_A, "demo"));
        when(serviceRepository.selectById(SERVICE_B)).thenReturn(ownedService(SERVICE_B, "other"));
        service = spy(new GitRepoService(serviceRepository, mock(CredentialResolver.class),
                mock(CredentialCipher.class), mock(PlatformProxyResolver.class)));
        remoteRefs = Map.of(
                "branches", List.of(Map.of("name", "main", "commit", "abc")),
                "tags", List.of(Map.of("name", "v1.0.0", "commit", "def")),
                "defaultBranch", "main");
        doReturn(remoteRefs).when(service).fetchRefs(any());
    }

    private static DeployService ownedService(long id, String name) {
        DeployService entity = new DeployService();
        entity.setId(id);
        entity.setName(name);
        entity.setPipelineSteps(PIPELINE);
        return entity;
    }

    /** Inside the TTL the listing comes from cache, and it is the very same payload */
    @Test
    void repeatedCallsAskTheRemoteOnce() {
        Map<String, Object> first = service.refs(SERVICE_A);
        Map<String, Object> second = service.refs(SERVICE_A);

        assertEquals(remoteRefs, first);
        assertEquals(first, second);
        verify(service, times(1)).fetchRefs(any());
    }

    /** Entries are keyed per service: another service never reads this one's listing */
    @Test
    void cacheIsPerService() {
        service.refs(SERVICE_A);
        service.refs(SERVICE_B);
        service.refs(SERVICE_A);

        // Two distinct services fetched once each; the repeat of A was served from its own entry
        verify(service, times(2)).fetchRefs(any());
    }

    /** An explicit refresh is what a "reload" affordance needs; it must not wait for expiry */
    @Test
    void forceSkipsTheCache() {
        service.refs(SERVICE_A);
        service.refs(SERVICE_A, true);

        verify(service, times(2)).fetchRefs(any());
    }

    /**
     * A failure is never cached: right after an unreachable remote (e.g. before the proxy is configured),
     * the next attempt must go out again instead of showing an empty dropdown for the whole TTL
     */
    @Test
    void failureIsNotCached() {
        Mockito.doThrow(new IllegalStateException("Failed to fetch branches/tags: connect timed out"))
                .doReturn(remoteRefs)
                .when(service)
                .fetchRefs(any());

        assertThrows(IllegalStateException.class, () -> service.refs(SERVICE_A));
        assertEquals(remoteRefs, service.refs(SERVICE_A));
        verify(service, times(2)).fetchRefs(any());
    }
}
