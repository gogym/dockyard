package com.dockyard.server.module.user.service;

import cn.hutool.crypto.digest.BCrypt;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.module.role.repository.DeployRoleRepository;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.domain.entity.DeployRole;
import com.dockyard.server.domain.entity.DeployUser;
import com.dockyard.server.common.CsvUtils;
import com.dockyard.server.domain.dto.resp.ProfileResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Self-service profile: view own profile, change nickname, change password.
 * <p>
 * Distinct from {@link DeployUserManager} (admin operating on others): this service only acts on
 * the current logged-in user (UserContext) and needs no business permission, just a valid token.
 * userId=0 is the config-file super-admin fallback account with no database record and no
 * self-service profile support.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeployUserRepository userRepository;
    private final DeployRoleRepository roleRepository;
    private final PermissionService permissionService;

    /**
     * Current user's profile (prefers the freshest nickname from the DB to avoid a stale one in the JWT)
     */
    public ProfileResp detail() {
        Long userId = UserContext.getUserId();
        PermissionService.AuthInfo authInfo = permissionService.resolve(userId);
        ProfileResp.ProfileRespBuilder builder = ProfileResp.builder()
                .id(userId)
                .account(UserContext.getAccount())
                .nickname(UserContext.getNickname())
                .roles(authInfo.getRoles())
                .permissions(new ArrayList<>(authInfo.getPermissions()))
                .superAdmin(authInfo.isSuperAdmin())
                .status(UserContext.getStatus());
        DeployUser user = loadUser(userId);
        if (user != null) {
            builder.nickname(user.getNickname())
                    .remark(user.getRemark())
                    .status(user.getStatus())
                    .lastLoginAt(format(user.getLastLoginAt()))
                    .createdAt(format(user.getCreatedAt()))
                    .roleNames(loadRoleNames(CsvUtils.splitToLongs(user.getRoleIds())));
        } else {
            // Config super-admin has no DB record; fall back to role codes for display
            builder.roleNames(new ArrayList<>(authInfo.getRoles()));
        }
        return builder.build();
    }

    /**
     * Changes the current user's nickname
     */
    public void updateNickname(String nickname) {
        DeployUser user = requireSelf();
        DeployUser update = new DeployUser();
        update.setId(user.getId());
        update.setNickname(nickname);
        userRepository.updateById(update);
        log.info("User changed nickname userId={} nickname={}", user.getId(), nickname);
    }

    /**
     * Changes the current user's password: verifies the old password (BCrypt over the frontend's
     * sha256 digest) and re-hashes the new one with a fresh salt. Changing the password also
     * invalidates all tokens issued to the user - the fastest way to stop a stolen session,
     * otherwise an attacker's old token stays valid for its 24h TTL; the current session must
     * log in again with the new password
     */
    public void changePassword(String oldPassword, String newPassword) {
        DeployUser user = requireSelf();
        if (!StringUtils.hasText(oldPassword) || !BCrypt.checkpw(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("Old password is incorrect");
        }
        if (!StringUtils.hasText(newPassword)) {
            throw new IllegalArgumentException("New password cannot be empty");
        }
        if (newPassword.equals(oldPassword)) {
            throw new IllegalArgumentException("New password must differ from the old one");
        }
        DeployUser update = new DeployUser();
        update.setId(user.getId());
        update.setPassword(BCrypt.hashpw(newPassword, BCrypt.gensalt()));
        userRepository.updateById(update);
        userRepository.invalidateTokens(user.getId());
        log.info("User changed password userId={}, all previously issued tokens invalidated", user.getId());
    }

    /**
     * Loads the current user's DB record; rejects the config super-admin (userId=0/null) and missing users outright
     */
    private DeployUser requireSelf() {
        Long userId = UserContext.getUserId();
        if (userId == null || userId == 0L) {
            throw new IllegalStateException("The config-file super-admin does not support self-service profile changes; adjust the server config instead");
        }
        DeployUser user = userRepository.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("User does not exist");
        }
        return user;
    }

    private DeployUser loadUser(Long userId) {
        if (userId == null || userId == 0L) {
            return null;
        }
        return userRepository.selectById(userId);
    }

    private List<String> loadRoleNames(List<Long> roleIds) {
        List<String> names = new ArrayList<>();
        if (roleIds.isEmpty()) {
            return names;
        }
        for (DeployRole role : roleRepository.selectBatchIds(roleIds)) {
            names.add(role.getName());
        }
        return names;
    }

    private String format(LocalDateTime time) {
        return time == null ? null : time.format(FMT);
    }
}
