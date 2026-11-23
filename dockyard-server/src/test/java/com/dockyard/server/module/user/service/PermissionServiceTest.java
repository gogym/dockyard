package com.dockyard.server.module.user.service;

import com.dockyard.server.module.role.repository.DeployRoleRepository;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.domain.entity.DeployRole;
import com.dockyard.server.domain.entity.DeployUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Permission-point resolution tests.
 * The permissions delivered by /auth/info are the single source of truth for front-end authorization checks:
 * the super-admin role must be expanded explicitly to '*', otherwise the front end can only guess super-admin
 * by the 'admin' role code, and renaming or adjusting the role would silently lose privileges.
 */
class PermissionServiceTest {

    private DeployUserRepository userRepository;
    private DeployRoleRepository roleRepository;
    private PermissionService permissionService;

    @BeforeEach
    void setUp() {
        userRepository = mock(DeployUserRepository.class);
        roleRepository = mock(DeployRoleRepository.class);
        permissionService = new PermissionService(userRepository, roleRepository);
    }

    @Test
    void adminRoleExpandsToWildcardPermission() {
        givenUser(101L, "1");
        mockRoleTable(List.of(role(1L, "admin", "deploy:view", 1)));

        PermissionService.AuthInfo info = permissionService.resolve(101L);

        assertTrue(info.getPermissions().contains(PermissionService.ALL_PERMISSION),
                "the admin role's permission points should expand to '*', actual=" + info.getPermissions());
        assertTrue(info.hasPermission("config:import"), "'*' should allow permission points not listed");
    }

    @Test
    void ordinaryRoleKeepsOnlyExplicitPoints() {
        givenUser(102L, "2");
        mockRoleTable(List.of(role(2L, "viewer", "deploy:view,audit:view", 1)));

        PermissionService.AuthInfo info = permissionService.resolve(102L);

        assertFalse(info.getPermissions().contains(PermissionService.ALL_PERMISSION));
        assertTrue(info.hasPermission("deploy:view"));
        assertFalse(info.hasPermission("deploy:trigger"), "a permission point not granted must be denied");
    }

    @Test
    void disabledRoleContributesNothing() {
        givenUser(103L, "1,2");
        mockRoleTable(List.of(role(1L, "admin", "deploy:view", 0),
                role(2L, "viewer", "audit:view", 1)));

        PermissionService.AuthInfo info = permissionService.resolve(103L);

        assertFalse(info.isSuperAdmin(), "a disabled role must not contribute super-admin privileges");
        assertTrue(info.hasPermission("audit:view"));
        assertFalse(info.hasPermission("deploy:view"));
    }

    @Test
    void configAccountIsSuperAdminWithoutAnyRow() {
        // The config account (userId 0) skips the DB and falls back to all permissions
        PermissionService.AuthInfo info = permissionService.resolve(0L);

        assertTrue(info.isSuperAdmin());
        assertTrue(info.hasPermission("anything:not:a:point"));
    }

    /** Role table fetched in batch by id: returns only the requested ids, mimicking real repository behavior */
    @SuppressWarnings("unchecked")
    private void mockRoleTable(List<DeployRole> available) {
        when(roleRepository.selectBatchIds(any(Collection.class))).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return available.stream().filter(role -> ids.contains(role.getId())).toList();
        });
    }

    private void givenUser(Long id, String roleIds) {
        DeployUser user = new DeployUser();
        user.setId(id);
        user.setRoleIds(roleIds);
        user.setStatus(1);
        when(userRepository.selectById(id)).thenReturn(user);
    }

    private DeployRole role(Long id, String code, String permissions, Integer status) {
        DeployRole role = new DeployRole();
        role.setId(id);
        role.setCode(code);
        role.setPermissions(permissions);
        role.setStatus(status);
        return role;
    }
}
