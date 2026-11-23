package com.dockyard.server.module.user.service;

import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.module.role.repository.DeployRoleRepository;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.domain.entity.DeployRole;
import com.dockyard.server.domain.entity.DeployUser;
import com.dockyard.server.domain.dto.req.UserListReq;
import com.dockyard.server.domain.dto.req.UserPasswordReq;
import com.dockyard.server.domain.dto.req.UserSaveReq;
import com.dockyard.server.common.CsvUtils;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.dto.resp.UserResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Deploy platform user management (RBAC): CRUD, password reset, enable/disable
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeployUserManager {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeployUserRepository userRepository;
    private final DeployRoleRepository roleRepository;
    private final PermissionService permissionService;

    /**
     * Paged user query
     */
    public PageInfo<UserResp> page(UserListReq req) {
        LambdaQueryWrapper<DeployUser> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(StringUtils.hasText(req.getAccount()), DeployUser::getAccount, req.getAccount())
               .like(StringUtils.hasText(req.getNickname()), DeployUser::getNickname, req.getNickname())
               .eq(req.getStatus() != null, DeployUser::getStatus, req.getStatus())
               .orderByDesc(DeployUser::getId);
        Page<DeployUser> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<DeployUser> resultPage = userRepository.selectPage(page, wrapper);
        List<DeployUser> records = resultPage.getRecords();
        Map<Long, String> roleNames = loadRoleNames(records);
        return PageInfo.<UserResp>builder()
                .pageNum(req.getPageNum())
                .pageSize(req.getPageSize())
                .total(resultPage.getTotal())
                .list(records.stream().map(u -> toResp(u, roleNames)).toList())
                .build();
    }

    /**
     * Creates/edits a user (an empty password on edit means unchanged)
     */
    public UserResp save(UserSaveReq req) {
        validateRoles(req.getRoleIds());
        DeployUser user;
        if (req.getId() != null) {
            user = userRepository.selectById(req.getId());
            if (user == null) {
                // Migration checkpoint 3/3: resource-not-found business errors use JenkinsBizException (51201)
                throw new JenkinsBizException(JenkinsErrorCode.RESOURCE_NOT_FOUND, "User not found");
            }
            DeployUser sameAccount = userRepository.findByAccount(req.getAccount());
            if (sameAccount != null && !sameAccount.getId().equals(req.getId())) {
                throw new IllegalArgumentException("Account already exists: " + req.getAccount());
            }
            assertManageable(user);
            user.setAccount(req.getAccount());
            user.setNickname(req.getNickname());
            user.setRemark(req.getRemark());
            user.setStatus(req.getStatus());
            user.setRoleIds(joinIds(req.getRoleIds()));
            // Password reset only when a new one was submitted on edit
            boolean passwordChanged = StringUtils.hasText(req.getPassword());
            if (passwordChanged) {
                user.setPassword(BCrypt.hashpw(req.getPassword(), BCrypt.gensalt()));
            }
            userRepository.updateById(user);
            if (passwordChanged) {
                // An admin password change also invalidates the user's existing tokens: offboarding
                // handovers and credential-leak response both rely on it, otherwise the holder's old token
                // keeps working within TTL and the change is pointless.
                // Must run after updateById and must not be followed by another full-row update: the entity
                // carries the stale invalidation baseline loaded earlier, and re-running updateById would
                // overwrite the freshly written baseline back (MyBatis-Plus updates non-null fields only)
                userRepository.invalidateTokens(user.getId());
            }
        } else {
            if (!StringUtils.hasText(req.getPassword())) {
                throw new IllegalArgumentException("A password is required when creating a user");
            }
            if (userRepository.findByAccount(req.getAccount()) != null) {
                throw new IllegalArgumentException("Account already exists: " + req.getAccount());
            }
            user = new DeployUser();
            user.setAccount(req.getAccount());
            user.setNickname(req.getNickname());
            user.setRemark(req.getRemark());
            user.setStatus(req.getStatus() == null ? 1 : req.getStatus());
            user.setRoleIds(joinIds(req.getRoleIds()));
            user.setPassword(BCrypt.hashpw(req.getPassword(), BCrypt.gensalt()));
            userRepository.insert(user);
        }
        permissionService.invalidate(user.getId());
        log.info("Saved user {} (id={}), operator={}", user.getAccount(), user.getId(), UserContext.getAccount());
        return toResp(user, loadRoleNames(List.of(user)));
    }

    /**
     * Resets a password
     */
    public void resetPassword(UserPasswordReq req) {
        DeployUser user = userRepository.selectById(req.getId());
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        assertManageable(user);
        DeployUser update = new DeployUser();
        update.setId(user.getId());
        update.setPassword(BCrypt.hashpw(req.getPassword(), BCrypt.gensalt()));
        userRepository.updateById(update);
        userRepository.invalidateTokens(user.getId());
        log.info("Reset user password id={}, all previously issued tokens invalidated, operator={}",
                user.getId(), UserContext.getAccount());
    }

    /**
     * Deletes a user (deleting the currently logged-in user is forbidden)
     */
    public void delete(Long id) {
        DeployUser user = userRepository.selectById(id);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        Long currentUserId = UserContext.getUserId();
        if (currentUserId != null && currentUserId.equals(id)) {
            throw new IllegalStateException("The currently logged-in user cannot be deleted");
        }
        assertManageable(user);
        userRepository.deleteById(id);
        permissionService.invalidate(id);
        log.info("Deleted user {} (id={}), operator={}", user.getAccount(), id, UserContext.getAccount());
    }

    /**
     * Validates that role IDs all exist and are enabled, and that the assignment is not a privilege escalation
     */
    private void validateRoles(List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED, "At least one role must be assigned");
        }
        List<DeployRole> roles = roleRepository.selectBatchIds(roleIds);
        if (roles.size() != roleIds.stream().distinct().count()) {
            throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED, "Invalid role present");
        }
        for (DeployRole role : roles) {
            if (role.getStatus() == null || role.getStatus() != 1) {
                throw new JenkinsBizException(JenkinsErrorCode.OPERATION_NOT_ALLOWED,
                        "Role is disabled and cannot be assigned: " + role.getName());
            }
        }
        // user:edit itself carries no "permission ceiling" semantics: without this check, an account holding
        // user:edit could attach the built-in admin role to itself and become a super-admin in one step
        PermissionService.AuthInfo operator = permissionService.resolve(UserContext.getUserId());
        if (operator.isSuperAdmin()) {
            return;
        }
        for (DeployRole role : roles) {
            if (PermissionService.SUPER_ROLE.equals(role.getCode())) {
                throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                        "The built-in admin role can only be assigned by a super-admin");
            }
            for (String permission : CsvUtils.split(role.getPermissions())) {
                if (!operator.hasPermission(permission)) {
                    throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                            "Role [" + role.getName() + "] contains permission codes you do not hold and cannot be assigned: " + permission);
                }
            }
        }
    }

    /**
     * Batch-loads the role-name mapping for the users (roleId -> name)
     */
    private Map<Long, String> loadRoleNames(List<DeployUser> users) {
        List<Long> allRoleIds = users.stream()
                .flatMap(u -> CsvUtils.splitToLongs(u.getRoleIds()).stream())
                .distinct()
                .collect(Collectors.toList());
        Map<Long, String> map = new HashMap<>();
        if (!allRoleIds.isEmpty()) {
            for (DeployRole role : roleRepository.selectBatchIds(allRoleIds)) {
                map.put(role.getId(), role.getName());
            }
        }
        return map;
    }

    private String joinIds(List<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    /**
     * Verifies the operator may manage the target account: the target's effective permissions must all be
     * contained in the operator's permissions.
     * <p>
     * user:edit means only "can edit the user table" and carries no "permission ceiling" semantics. Without
     * this check, an account holding user:edit could reset the built-in admin's password (or rename/disable
     * it) and then log in as super-admin — {@link #validateRoles} already enforces the same rule for role
     * assignment, and editing someone else must be gated the same way
     */
    private void assertManageable(DeployUser target) {
        PermissionService.AuthInfo operator = permissionService.resolve(UserContext.getUserId());
        if (operator.isSuperAdmin()) {
            return;
        }
        PermissionService.AuthInfo subject = permissionService.resolve(target.getId());
        if (subject.isSuperAdmin()) {
            throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                    "The built-in admin account can only be maintained by a super-admin: " + target.getAccount());
        }
        List<String> exceeding = subject.getPermissions().stream()
                .filter(p -> !operator.hasPermission(p))
                .toList();
        if (!exceeding.isEmpty()) {
            throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                    "The target account holds permissions you lack and cannot be managed: " + String.join(",", exceeding));
        }
    }

    private UserResp toResp(DeployUser user, Map<Long, String> roleNames) {
        List<Long> roleIds = CsvUtils.splitToLongs(user.getRoleIds());
        List<String> names = roleIds.stream()
                .map(id -> roleNames.getOrDefault(id, String.valueOf(id)))
                .collect(Collectors.toList());
        return UserResp.builder()
                .id(user.getId())
                .account(user.getAccount())
                .nickname(user.getNickname())
                .roleIds(roleIds)
                .roleNames(names)
                .remark(user.getRemark())
                .status(user.getStatus())
                .lastLoginAt(user.getLastLoginAt() == null ? null : user.getLastLoginAt().format(FMT))
                .createdAt(user.getCreatedAt() == null ? null : user.getCreatedAt().format(FMT))
                .build();
    }
}
