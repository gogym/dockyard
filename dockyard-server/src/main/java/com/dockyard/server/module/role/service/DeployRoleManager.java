package com.dockyard.server.module.role.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.module.role.repository.DeployRoleRepository;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.module.user.service.PermissionService;
import com.dockyard.server.domain.entity.DeployRole;
import com.dockyard.server.domain.entity.DeployUser;
import com.dockyard.server.domain.dto.req.RoleListReq;
import com.dockyard.server.domain.dto.req.RoleSaveReq;
import com.dockyard.server.common.CsvUtils;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.dto.resp.RoleResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Deploy platform role management (RBAC): CRUD and permission assignment
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeployRoleManager {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Built-in role code, delete-prohibited */
    private static final String BUILT_IN_ADMIN = "admin";

    /** Valid permission codes within the permission catalog (whitelist applied before writing a role, same source as the grant UI) */
    private static final Set<String> KNOWN_PERMISSIONS = Permissions.catalog().stream()
            .map(Permissions.CatalogItem::code)
            .collect(Collectors.toUnmodifiableSet());

    private final DeployRoleRepository roleRepository;
    private final DeployUserRepository userRepository;
    private final PermissionService permissionService;

    /**
     * Paged role query
     */
    public PageInfo<RoleResp> page(RoleListReq req) {
        LambdaQueryWrapper<DeployRole> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(StringUtils.hasText(req.getCode()), DeployRole::getCode, req.getCode())
               .like(StringUtils.hasText(req.getName()), DeployRole::getName, req.getName())
               .eq(req.getStatus() != null, DeployRole::getStatus, req.getStatus())
               .orderByAsc(DeployRole::getId);
        Page<DeployRole> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<DeployRole> resultPage = roleRepository.selectPage(page, wrapper);
        return PageInfo.<RoleResp>builder()
                .pageNum(req.getPageNum())
                .pageSize(req.getPageSize())
                .total(resultPage.getTotal())
                .list(resultPage.getRecords().stream().map(this::toResp).toList())
                .build();
    }

    /**
     * All enabled roles (for the user role-assignment dropdown)
     */
    public List<RoleResp> listEnabled() {
        LambdaQueryWrapper<DeployRole> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployRole::getStatus, 1).orderByAsc(DeployRole::getId);
        return roleRepository.selectList(wrapper).stream().map(this::toResp).toList();
    }

    /**
     * Permission catalog (renders the frontend grant UI)
     */
    public List<Permissions.CatalogItem> catalog() {
        return Permissions.catalog();
    }

    /**
     * Create/update role
     */
    public RoleResp save(RoleSaveReq req) {
        // A role is the carrier of permissions: validating only "can this caller write the table" would hand the
        // entire grant surface to role:edit, so intersect the granted permissions with the operator's own first
        PermissionService.AuthInfo operator = permissionService.resolve(UserContext.getUserId());
        String permissions = joinPermissions(req.getPermissions(), operator);
        requireSuperAdminForAdminRole(req.getCode(), operator);
        DeployRole role;
        if (req.getId() != null) {
            role = roleRepository.selectById(req.getId());
            if (role == null) {
                throw new JenkinsBizException(JenkinsErrorCode.RESOURCE_NOT_FOUND, "Role not found");
            }
            requireSuperAdminForAdminRole(role.getCode(), operator);
            DeployRole sameCode = roleRepository.findByCode(req.getCode());
            if (sameCode != null && !sameCode.getId().equals(req.getId())) {
                throw new IllegalArgumentException("Role code already exists: " + req.getCode());
            }
            role.setCode(req.getCode());
            role.setName(req.getName());
            role.setRemark(req.getRemark());
            role.setStatus(req.getStatus());
            role.setPermissions(permissions);
            roleRepository.updateById(role);
        } else {
            if (roleRepository.findByCode(req.getCode()) != null) {
                throw new IllegalArgumentException("Role code already exists: " + req.getCode());
            }
            role = new DeployRole();
            role.setCode(req.getCode());
            role.setName(req.getName());
            role.setRemark(req.getRemark());
            role.setStatus(req.getStatus() == null ? 1 : req.getStatus());
            role.setPermissions(permissions);
            roleRepository.insert(role);
        }
        // A role permission change affects all related users, so clear the whole cache
        permissionService.invalidateAll();
        log.info("Saved role {} (id={}), operator={}", role.getCode(), role.getId(), UserContext.getAccount());
        return toResp(role);
    }

    /**
     * Delete role (the built-in admin role and roles referenced by users are delete-prohibited)
     */
    public void delete(Long id) {
        DeployRole role = roleRepository.selectById(id);
        if (role == null) {
            throw new IllegalArgumentException("Role not found");
        }
        if (BUILT_IN_ADMIN.equals(role.getCode())) {
            throw new IllegalStateException("The built-in admin role cannot be deleted");
        }
        if (isRoleInUse(id)) {
            throw new IllegalStateException("This role is referenced by users and cannot be deleted");
        }
        roleRepository.deleteById(id);
        permissionService.invalidateAll();
        log.info("Deleted role {} (id={}), operator={}", role.getCode(), id, UserContext.getAccount());
    }

    /**
     * Whether the role is referenced by any user's roleIds
     */
    private boolean isRoleInUse(Long roleId) {
        List<DeployUser> users = userRepository.selectList(new LambdaQueryWrapper<>());
        String target = String.valueOf(roleId);
        for (DeployUser user : users) {
            if (!StringUtils.hasText(user.getRoleIds())) {
                continue;
            }
            boolean used = Arrays.stream(user.getRoleIds().split(","))
                    .map(String::trim)
                    .anyMatch(target::equals);
            if (used) {
                return true;
            }
        }
        return false;
    }

    /**
     * Normalizes the permission list and performs privilege-escalation checks: codes must be in the permission
     * catalog, and non-super-admins can only grant permissions they themselves hold.
     * <p>
     * Codes outside the catalog have no consuming API and would be silently ignored by the grant UI; keeping
     * them only misleads people into thinking they were granted, so they are rejected outright instead of passed through
     */
    private String joinPermissions(List<String> permissions, PermissionService.AuthInfo operator) {
        if (permissions == null || permissions.isEmpty()) {
            return "";
        }
        List<String> cleaned = permissions.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .collect(Collectors.toList());
        for (String code : cleaned) {
            if (PermissionService.ALL_PERMISSION.equals(code)) {
                if (!operator.isSuperAdmin()) {
                    throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                            "Only a super admin can grant the all-permissions wildcard '*'");
                }
                continue;
            }
            if (!KNOWN_PERMISSIONS.contains(code)) {
                throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED, "Unknown permission code: " + code);
            }
            if (!operator.hasPermission(code)) {
                throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                        "Cannot grant a permission you do not hold yourself: " + code);
            }
        }
        return String.join(",", cleaned);
    }

    /**
     * Tightens write access to the built-in super-admin role: PermissionService decides super-adminship by the
     * role code admin, so creating or renaming a role with code admin is equivalent to minting a super admin,
     * not just an empty role
     */
    private void requireSuperAdminForAdminRole(String code, PermissionService.AuthInfo operator) {
        if (BUILT_IN_ADMIN.equals(code) && !operator.isSuperAdmin()) {
            throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                    "The built-in admin role (admin) can only be maintained by a super admin");
        }
    }

    private RoleResp toResp(DeployRole role) {
        return RoleResp.builder()
                .id(role.getId())
                .code(role.getCode())
                .name(role.getName())
                .permissions(CsvUtils.split(role.getPermissions()))
                .remark(role.getRemark())
                .status(role.getStatus())
                .createdAt(role.getCreatedAt() == null ? null : role.getCreatedAt().format(FMT))
                .build();
    }
}
