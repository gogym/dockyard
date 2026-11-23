package com.dockyard.server.common.auth;

import java.util.List;

/**
 * Permission point constants and catalog (aligned with the frontend permission constant table).
 * <p>
 * Naming convention: {module}:{action}; actions cover view/edit/delete plus
 * business-specific actions.
 */
public final class Permissions {

    private Permissions() {
    }

    // Servers
    public static final String SERVER_VIEW = "server:view";
    public static final String SERVER_EDIT = "server:edit";
    public static final String SERVER_DELETE = "server:delete";

    // Services
    public static final String SERVICE_VIEW = "service:view";
    public static final String SERVICE_EDIT = "service:edit";
    public static final String SERVICE_DELETE = "service:delete";

    // Deploys
    public static final String DEPLOY_VIEW = "deploy:view";
    public static final String DEPLOY_CREATE = "deploy:create";
    public static final String DEPLOY_CANCEL = "deploy:cancel";
    public static final String DEPLOY_APPROVE = "deploy:approve";
    public static final String DEPLOY_CLEANUP = "deploy:cleanup";

    // Repositories (branch/commit/diff queries; access remote repos as the platform)
    public static final String REPO_VIEW = "repo:view";

    // Toolchains
    public static final String TOOLCHAIN_VIEW = "toolchain:view";
    public static final String TOOLCHAIN_EDIT = "toolchain:edit";
    public static final String TOOLCHAIN_DELETE = "toolchain:delete";

    // Credentials
    public static final String CREDENTIAL_VIEW = "credential:view";
    public static final String CREDENTIAL_EDIT = "credential:edit";
    public static final String CREDENTIAL_DELETE = "credential:delete";

    // Audit
    public static final String AUDIT_VIEW = "audit:view";
    public static final String AUDIT_EXPORT = "audit:export";

    // Monitoring
    public static final String MONITOR_VIEW = "monitor:view";
    public static final String MONITOR_EDIT = "monitor:edit";

    // Triggers
    public static final String TRIGGER_VIEW = "trigger:view";
    public static final String TRIGGER_FIRE = "trigger:fire";

    // Environments
    public static final String ENV_VIEW = "env:view";
    public static final String ENV_EDIT = "env:edit";
    public static final String ENV_DELETE = "env:delete";

    // Orchestration groups
    public static final String GROUP_VIEW = "group:view";
    public static final String GROUP_EDIT = "group:edit";
    public static final String GROUP_DELETE = "group:delete";
    public static final String GROUP_PUBLISH = "group:publish";

    // Config import/export
    public static final String CONFIG_EXPORT = "config:export";
    public static final String CONFIG_IMPORT = "config:import";

    // System administration
    public static final String USER_VIEW = "user:view";
    public static final String USER_EDIT = "user:edit";
    public static final String USER_DELETE = "user:delete";
    public static final String ROLE_VIEW = "role:view";
    public static final String ROLE_EDIT = "role:edit";
    public static final String ROLE_DELETE = "role:delete";

    // Notification channels
    public static final String NOTIFY_VIEW = "notify:view";
    public static final String NOTIFY_EDIT = "notify:edit";

    /**
     * Catalog entry (rendered by the frontend role authorization page)
     */
    public record CatalogItem(String group, String code, String label) {
    }

    /**
     * Permission catalog grouped by module; labels are user-facing display names
     */
    public static List<CatalogItem> catalog() {
        return List.of(
                new CatalogItem("Server", SERVER_VIEW, "View servers"),
                new CatalogItem("Server", SERVER_EDIT, "Edit servers"),
                new CatalogItem("Server", SERVER_DELETE, "Delete servers"),
                new CatalogItem("Service", SERVICE_VIEW, "View services"),
                new CatalogItem("Service", SERVICE_EDIT, "Edit services"),
                new CatalogItem("Service", SERVICE_DELETE, "Delete services"),
                new CatalogItem("Deploy", DEPLOY_VIEW, "View deploys"),
                new CatalogItem("Deploy", DEPLOY_CREATE, "Create deploys"),
                new CatalogItem("Deploy", DEPLOY_CANCEL, "Cancel deploys"),
                new CatalogItem("Deploy", DEPLOY_APPROVE, "Approve deploys"),
                new CatalogItem("Deploy", DEPLOY_CLEANUP, "Clean builder disk"),
                new CatalogItem("Repository", REPO_VIEW, "View branches & commits"),
                new CatalogItem("Toolchain", TOOLCHAIN_VIEW, "View toolchains"),
                new CatalogItem("Toolchain", TOOLCHAIN_EDIT, "Edit toolchains"),
                new CatalogItem("Toolchain", TOOLCHAIN_DELETE, "Delete toolchains"),
                new CatalogItem("Credential", CREDENTIAL_VIEW, "View credentials"),
                new CatalogItem("Credential", CREDENTIAL_EDIT, "Edit credentials"),
                new CatalogItem("Credential", CREDENTIAL_DELETE, "Delete credentials"),
                new CatalogItem("Audit", AUDIT_VIEW, "View audit logs"),
                new CatalogItem("Audit", AUDIT_EXPORT, "Export audit logs"),
                new CatalogItem("Monitor", MONITOR_VIEW, "View resource monitoring"),
                new CatalogItem("Monitor", MONITOR_EDIT, "Edit alert rules"),
                new CatalogItem("Trigger", TRIGGER_VIEW, "View triggers"),
                new CatalogItem("Trigger", TRIGGER_FIRE, "Fire deploys manually"),
                new CatalogItem("Environment", ENV_VIEW, "View environments"),
                new CatalogItem("Environment", ENV_EDIT, "Edit environments"),
                new CatalogItem("Environment", ENV_DELETE, "Delete environments"),
                new CatalogItem("Orchestration", GROUP_VIEW, "View orchestration groups"),
                new CatalogItem("Orchestration", GROUP_EDIT, "Edit orchestration groups"),
                new CatalogItem("Orchestration", GROUP_DELETE, "Delete orchestration groups"),
                new CatalogItem("Orchestration", GROUP_PUBLISH, "Publish orchestration groups"),
                new CatalogItem("Config", CONFIG_EXPORT, "Export config"),
                new CatalogItem("Config", CONFIG_IMPORT, "Import config"),
                new CatalogItem("System", USER_VIEW, "View users"),
                new CatalogItem("System", USER_EDIT, "Edit users"),
                new CatalogItem("System", USER_DELETE, "Delete users"),
                new CatalogItem("System", ROLE_VIEW, "View roles"),
                new CatalogItem("System", ROLE_EDIT, "Edit roles"),
                new CatalogItem("System", ROLE_DELETE, "Delete roles"),
                new CatalogItem("Notification", NOTIFY_VIEW, "View notify channels"),
                new CatalogItem("Notification", NOTIFY_EDIT, "Edit notify channels")
        );
    }
}
