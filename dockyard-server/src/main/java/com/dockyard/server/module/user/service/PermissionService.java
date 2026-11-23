package com.dockyard.server.module.user.service;

import com.dockyard.server.module.role.repository.DeployRoleRepository;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.common.CsvUtils;
import com.dockyard.server.domain.entity.DeployRole;
import com.dockyard.server.domain.entity.DeployUser;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Permission resolution service: resolves role codes and permission set by userId with a local cache.
 * <p>
 * Convention: userId 0/null is the config-file super-admin fallback with all permissions ('*').
 * A user with '*' in any role's permissions holds all permissions.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PermissionService {

    /** Wildcard for all permissions */
    public static final String ALL_PERMISSION = "*";

    /** Super-admin role code (config account fallback) */
    public static final String SUPER_ROLE = "admin";

    private final DeployUserRepository userRepository;
    private final DeployRoleRepository roleRepository;

    /** Permission cache: 60s expiry to avoid a DB hit per request; invalidated proactively on user/role changes */
    private final Cache<Long, AuthInfo> cache = CacheBuilder.newBuilder()
            .expireAfterWrite(60, TimeUnit.SECONDS)
            .maximumSize(2000)
            .build();

    /**
     * Resolves user permissions (cached)
     */
    public AuthInfo resolve(Long userId) {
        if (userId == null || userId == 0L) {
            // Config-file super-admin fallback: all permissions
            return AuthInfo.superAdmin();
        }
        AuthInfo cached = cache.getIfPresent(userId);
        if (cached != null) {
            return cached;
        }
        AuthInfo info = load(userId);
        cache.put(userId, info);
        return info;
    }

    private AuthInfo load(Long userId) {
        DeployUser user = userRepository.selectById(userId);
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            return new AuthInfo(new ArrayList<>(), new LinkedHashSet<>());
        }
        List<Long> roleIds = CsvUtils.splitToLongs(user.getRoleIds());
        if (roleIds.isEmpty()) {
            return new AuthInfo(new ArrayList<>(), new LinkedHashSet<>());
        }
        List<DeployRole> roles = roleRepository.selectBatchIds(roleIds);
        List<String> codes = new ArrayList<>();
        Set<String> permissions = new LinkedHashSet<>();
        for (DeployRole role : roles) {
            if (role.getStatus() == null || role.getStatus() != 1) {
                continue;
            }
            codes.add(role.getCode());
            for (String p : CsvUtils.split(role.getPermissions())) {
                permissions.add(p);
            }
        }
        // The super-admin role (built-in admin, code cannot be deleted) explicitly carries '*':
        // authorization already grants by super, and expanding it explicitly makes /auth/info the
        // single source of truth for permissions so the frontend never infers super-admin from role codes
        if (codes.contains(SUPER_ROLE)) {
            permissions.add(ALL_PERMISSION);
        }
        return new AuthInfo(codes, permissions);
    }

    /**
     * Whether the user holds the given permission ('*' or exact match)
     */
    public boolean hasPermission(Long userId, String required) {
        AuthInfo info = resolve(userId);
        return info.hasPermission(required);
    }

    /**
     * Invalidates one user's cache entry (call after user/role changes)
     */
    public void invalidate(Long userId) {
        if (userId != null) {
            cache.invalidate(userId);
        }
    }

    /**
     * Invalidates the whole cache (role permission changes can affect many users; a full clear is safest)
     */
    public void invalidateAll() {
        cache.invalidateAll();
    }

    /**
     * Permission snapshot: role codes + permission set
     */
    public static class AuthInfo {
        private final List<String> roles;
        private final Set<String> permissions;

        public AuthInfo(List<String> roles, Set<String> permissions) {
            this.roles = roles;
            this.permissions = permissions;
        }

        static AuthInfo superAdmin() {
            Set<String> all = new LinkedHashSet<>();
            all.add(ALL_PERMISSION);
            return new AuthInfo(List.of(SUPER_ROLE), all);
        }

        public List<String> getRoles() {
            return roles;
        }

        public Set<String> getPermissions() {
            return permissions;
        }

        public boolean isSuperAdmin() {
            return permissions.contains(ALL_PERMISSION) || roles.contains(SUPER_ROLE);
        }

        public boolean hasPermission(String required) {
            if (required == null || required.isBlank()) {
                return true;
            }
            return isSuperAdmin() || permissions.contains(required);
        }
    }
}
