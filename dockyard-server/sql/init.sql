-- ================================================================================================================
-- DockYard database initialization script (MySQL 8.x, utf8mb4)
--
-- Creates the `dockyard` database with all tables and built-in seed data.
-- Every statement is idempotent (IF NOT EXISTS / INSERT IGNORE / conditional inserts), so the
-- script is safe to re-run against a partially initialized database.
--
-- No default users or roles are seeded: the super admin comes from the configured
-- fallback account (DOCKYARD_JENKINS_LOGIN_USERNAME / DOCKYARD_JENKINS_LOGIN_PASSWORD,
-- userId=0 grants all permissions), and the first admin role/business accounts are
-- created from the UI after login - this keeps default credentials out of the script.
--
-- Usage:
--   mysql -u root -p < init.sql
-- ================================================================================================================

CREATE DATABASE IF NOT EXISTS `dockyard` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

USE `dockyard`;

-- ================================================================================================================
-- Deploy target servers (SSH-reachable deployment targets)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_server` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `name` VARCHAR(64) NOT NULL COMMENT 'Server name',
  `host` VARCHAR(128) NOT NULL COMMENT 'Server address (IP or hostname)',
  `ssh_port` INT NOT NULL DEFAULT 22 COMMENT 'SSH port',
  `ssh_user` VARCHAR(64) NOT NULL COMMENT 'SSH username',
  `auth_type` VARCHAR(16) NOT NULL DEFAULT 'password' COMMENT 'Auth method: password / private_key',
  `role` VARCHAR(16) NOT NULL DEFAULT 'target' COMMENT 'Purpose: target-deploy only, builder-build only, both',
  `is_local` TINYINT NOT NULL DEFAULT 0 COMMENT 'Built-in local machine record: 1 yes 0 no (no SSH involved; deletable, re-addable from the UI afterwards)',
  `credential` VARCHAR(4096) NOT NULL COMMENT 'Encrypted credential (AES-encrypted password or private key)',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `env_id` BIGINT DEFAULT NULL COMMENT 'Owning environment ID (NULL = not assigned to any environment)',
  `git_proxy` VARCHAR(255) DEFAULT NULL COMMENT 'Outbound HTTP(S) proxy of this machine (http://host:port, no credentials). Used by source checkout on the build machine; on the platform-host record it also proxies the in-process repo browsing (JGit)',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`),
  KEY `idx_status` (`status`),
  KEY `idx_env` (`env_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy target servers';

-- Upgrade path: `CREATE TABLE IF NOT EXISTS` above leaves an existing t_deploy_server untouched,
-- so the git_proxy column must be added explicitly (MySQL has no ADD COLUMN IF NOT EXISTS; the
-- INFORMATION_SCHEMA guard keeps the statement re-runnable).
SET @has_git_proxy = (SELECT COUNT(*) FROM `information_schema`.`COLUMNS`
  WHERE `TABLE_SCHEMA` = DATABASE() AND `TABLE_NAME` = 't_deploy_server' AND `COLUMN_NAME` = 'git_proxy');
SET @add_git_proxy = IF(@has_git_proxy = 0,
  'ALTER TABLE `t_deploy_server` ADD COLUMN `git_proxy` VARCHAR(255) DEFAULT NULL COMMENT ''Outbound HTTP(S) proxy of this machine (http://host:port, no credentials). Used by source checkout on the build machine; on the platform-host record it also proxies the in-process repo browsing (JGit)'' AFTER `env_id`',
  'SELECT 1');
PREPARE stmt FROM @add_git_proxy;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Built-in "Local Machine" record (exists from initial setup; credential is a placeholder
-- empty string because the local machine is never reached via SSH).
-- It can be deleted; the server page can re-discover and re-create it (idempotent, the
-- backend prevents duplicate local records).
INSERT IGNORE INTO `t_deploy_server`
  (`id`, `name`, `host`, `ssh_port`, `ssh_user`, `auth_type`, `role`, `is_local`, `credential`, `remark`, `status`)
VALUES
  (1, 'Local Machine', '127.0.0.1', 22, 'local', 'password', 'builder', 1, '', 'Built-in: host machine running the platform. Build-type steps run locally without SSH; deletable, re-addable via the server page', 1);

-- ================================================================================================================
-- Deploy credentials (central store for git tokens / registry credentials etc., referenced
-- by name from pipeline steps)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_credential` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `name` VARCHAR(64) NOT NULL COMMENT 'Credential name (unique, referenced by pipeline steps)',
  `type` VARCHAR(32) NOT NULL COMMENT 'Type: git_token-repo token, registry-image registry, username_password, secret-generic',
  `username` VARCHAR(128) DEFAULT NULL COMMENT 'Username (for registry / username_password types)',
  `secret` TEXT NOT NULL COMMENT 'Ciphertext (AES-GCM with `enc1:` prefix)',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy credentials';

-- ================================================================================================================
-- Deployable service registry (generic; not tied to any specific application set)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_service` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `name` VARCHAR(64) NOT NULL COMMENT 'Service key (globally unique; equals the compose service name in compose deployments)',
  `display_name` VARCHAR(64) DEFAULT NULL COMMENT 'Display name (used on pages)',
  `deploy_type` VARCHAR(32) NOT NULL DEFAULT 'docker_compose' COMMENT 'Deploy type: docker_compose / custom_script',
  `service_type` VARCHAR(16) NOT NULL DEFAULT 'backend' COMMENT 'Service type: backend / frontend / infra',
  `deploy_dir` VARCHAR(255) DEFAULT NULL COMMENT 'Deploy directory (docker compose project dir, e.g. /opt/dockyard/deploy; required for docker_compose)',
  `pipeline_steps` TEXT DEFAULT NULL COMMENT 'Pipeline step definitions (JSON array, each item {type,name,config}; falls back to defaults per deploy_type when empty)',
  `variables` TEXT DEFAULT NULL COMMENT 'Service-level variable group (JSON object {"KEY":"value"}, referenced as ${KEY} in step configs)',
  `default_server_id` BIGINT DEFAULT NULL COMMENT 'Default deploy target server ID (for webhook/cron triggers)',
  `build_server_id` BIGINT DEFAULT NULL COMMENT 'Build server ID (empty = build-type steps run on the platform local machine)',
  `webhook_token` VARCHAR(64) DEFAULT NULL COMMENT 'Webhook trigger token (UUID, appended to the unauthenticated trigger URL)',
  `webhook_branch` VARCHAR(128) DEFAULT NULL COMMENT 'Webhook branch match rule (empty=all; prefix* wildcard; otherwise exact)',
  `webhook_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT 'Webhook trigger: 1-on 0-off',
  `cron_expression` VARCHAR(64) DEFAULT NULL COMMENT 'Scheduled build cron expression (Spring 6-field)',
  `cron_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT 'Scheduled build: 1-on 0-off',
  `notify_success` TINYINT NOT NULL DEFAULT 0 COMMENT 'Send notification on deploy success too: 1-on 0-off',
  `notify_channel_ids` VARCHAR(255) DEFAULT NULL COMMENT 'Selected global notify channel IDs (comma-separated delivery targets for deploy success/failure; empty = no notification)',
  `approval_required` TINYINT NOT NULL DEFAULT 0 COMMENT 'Deploy requires approval: 1-on 0-off',
  `clean_workspace` TINYINT NOT NULL DEFAULT 0 COMMENT 'Auto-clean the local workspace after a successful deploy: 1-on 0-off',
  `auto_rollback` TINYINT NOT NULL DEFAULT 0 COMMENT 'Auto rollback to the last successful version on deploy failure: 1-on 0-off',
  `health_check_url` VARCHAR(255) DEFAULT NULL COMMENT 'Health check URL (e.g. http://localhost:8080/actuator/health); empty = skip health check',
  `health_timeout_seconds` INT NOT NULL DEFAULT 300 COMMENT 'Health check timeout (seconds)',
  `health_interval_seconds` INT NOT NULL DEFAULT 10 COMMENT 'Health check polling interval (seconds)',
  `default_tag` VARCHAR(64) NOT NULL DEFAULT 'latest' COMMENT 'Default image tag',
  `tag_env_key` VARCHAR(64) DEFAULT NULL COMMENT 'Image tag env var name referenced by the service in docker-compose.yml (e.g. APP_IMAGE_TAG; leave empty for fixed-tag images)',
  `script_commands` TEXT DEFAULT NULL COMMENT 'Command list for custom_script (JSON array, one command per item)',
  `deploy_files` TEXT DEFAULT NULL COMMENT 'Deploy file definitions (JSON array, each item {path,content,mode}; delivered to the target server by the deploy_files step)',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT 'Sort order',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`),
  KEY `idx_status` (`status`),
  KEY `idx_sort_order` (`sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deployable service registry';

-- ================================================================================================================
-- Deploy task (one concrete deploy action with full status)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_task` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `server_id` BIGINT NOT NULL COMMENT 'Target server ID',
  `server_name` VARCHAR(64) NOT NULL COMMENT 'Server name (snapshot, keeps history accurate after server deletion)',
  `service_id` BIGINT NOT NULL COMMENT 'Service ID',
  `service_name` VARCHAR(64) NOT NULL COMMENT 'Service key (snapshot, keeps history accurate after service deletion)',
  `action` VARCHAR(16) NOT NULL DEFAULT 'update' COMMENT 'Action: update / restart / stop / start',
  `deploy_tag` VARCHAR(64) NOT NULL DEFAULT 'latest' COMMENT 'Image tag',
  `branch_override` VARCHAR(128) DEFAULT NULL COMMENT 'Branch/tag override (replaces the branch of the git_checkout step when set)',
  `profile` VARCHAR(32) DEFAULT NULL COMMENT 'Spring profile (e.g. prod/test/dev); empty = reuse the server .env',
  `jvm_opts` VARCHAR(512) DEFAULT NULL COMMENT 'JVM options (e.g. -Xms1g -Xmx2g)',
  `steps_snapshot` TEXT DEFAULT NULL COMMENT 'Pipeline step definitions frozen at execution time (JSON array, protects running tasks from config changes)',
  `trigger_type` VARCHAR(16) NOT NULL DEFAULT 'manual' COMMENT 'Trigger: manual / rollback / auto_rollback / retry / webhook / cron',
  `trigger_by` VARCHAR(64) DEFAULT NULL COMMENT 'Triggered by',
  `status` VARCHAR(32) NOT NULL DEFAULT 'pending' COMMENT 'Status: pending / awaiting_approval / running / success / failed / canceled / interrupted',
  `error_msg` VARCHAR(1024) DEFAULT NULL COMMENT 'Failure reason (includes the failed step)',
  `retry_from_task_id` BIGINT DEFAULT NULL COMMENT 'Source task ID for resumable retry (NULL = not a resumed task)',
  `retry_from_step_no` INT DEFAULT NULL COMMENT 'Resume start step number',
  `env_id` BIGINT DEFAULT NULL COMMENT 'Target environment ID (NULL for historical tasks)',
  `start_time` DATETIME DEFAULT NULL COMMENT 'Execution start time',
  `end_time` DATETIME DEFAULT NULL COMMENT 'Execution end time',
  `cost_ms` BIGINT DEFAULT NULL COMMENT 'Duration (ms)',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  KEY `idx_server_id` (`server_id`),
  KEY `idx_service_id` (`service_id`),
  KEY `idx_server_service_status` (`server_id`, `service_name`, `status`),
  KEY `idx_status` (`status`),
  KEY `idx_created_at` (`created_at`),
  KEY `idx_env` (`env_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy tasks';

-- ================================================================================================================
-- Deploy task log (line-by-line command output; SSE real-time push + batch persistence)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_task_log` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `task_id` BIGINT NOT NULL COMMENT 'Task ID',
  `line_no` INT NOT NULL COMMENT 'Line number (incrementing within the task)',
  `step_no` INT DEFAULT NULL COMMENT 'Owning step number (NULL for task head/tail logs)',
  `content` TEXT NOT NULL COMMENT 'Log content (single line)',
  `log_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Recorded at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_line` (`task_id`, `line_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy task logs';

-- ================================================================================================================
-- Deploy task step (per-step pipeline execution status; data source for the frontend step bar)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_task_step` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `task_id` BIGINT NOT NULL COMMENT 'Task ID',
  `step_no` INT NOT NULL COMMENT 'Step number (1-based, configuration order)',
  `name` VARCHAR(64) NOT NULL COMMENT 'Step name',
  `type` VARCHAR(32) NOT NULL COMMENT 'Step type: git_checkout/script/docker_login/docker_build/docker_push/docker_run/compose_deploy/health_check',
  `status` VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'Status: pending / running / success / failed / skipped',
  `error_msg` VARCHAR(1024) DEFAULT NULL COMMENT 'Failure reason',
  `start_time` DATETIME DEFAULT NULL COMMENT 'Start time',
  `end_time` DATETIME DEFAULT NULL COMMENT 'End time',
  `log_start_line` INT DEFAULT NULL COMMENT 'First log line number of this step',
  `log_end_line` INT DEFAULT NULL COMMENT 'Last log line number of this step',
  PRIMARY KEY (`id`),
  KEY `idx_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy task steps';

-- ================================================================================================================
-- Build toolchain (JDK/Maven/Node/Gradle installed on the platform or build hosts, injected
-- in host mode for source builds)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_toolchain` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `name` VARCHAR(64) NOT NULL COMMENT 'Toolchain name',
  `type` VARCHAR(32) NOT NULL COMMENT 'Type: jdk / maven / node / gradle',
  `server_id` BIGINT DEFAULT NULL COMMENT 'Owning build server ID (required; for the local machine it is the real ID of the is_local=1 record, no longer NULL)',
  `home_path` VARCHAR(255) NOT NULL COMMENT 'Install home directory (absolute path on the host, e.g. /opt/jdk-21)',
  `version` VARCHAR(128) DEFAULT NULL COMMENT 'Version (auto-detected via -version on save and backfilled)',
  `last_probed_at` DATETIME DEFAULT NULL COMMENT 'Last probe time (backfilled on save/re-probe, also on failure)',
  `last_probe_ok` TINYINT(1) DEFAULT NULL COMMENT 'Last probe result (NULL = never probed, failure state persisted)',
  `last_probe_error` VARCHAR(500) DEFAULT NULL COMMENT 'Last probe failure reason (NULL on success)',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`),
  KEY `idx_status` (`status`),
  KEY `idx_server` (`server_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Build toolchains';

-- ================================================================================================================
-- Operation audit log
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_audit` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `action` VARCHAR(64) NOT NULL COMMENT 'Action: task_create/task_retry/task_rollback/task_approve/task_reject/service_save/service_delete/service_copy/toolchain_save/toolchain_delete/toolchain_reprobe/disk_cleanup',
  `target_type` VARCHAR(32) NOT NULL COMMENT 'Target type: task / service / toolchain / system',
  `target_id` BIGINT DEFAULT NULL COMMENT 'Target ID',
  `target_name` VARCHAR(128) DEFAULT NULL COMMENT 'Target name (snapshot, keeps history accurate after target deletion)',
  `detail` VARCHAR(500) DEFAULT NULL COMMENT 'Detail summary',
  `operator` VARCHAR(64) DEFAULT NULL COMMENT 'Operator account (system for system actions)',
  `operator_ip` VARCHAR(64) DEFAULT NULL COMMENT 'Operator IP (empty outside HTTP context)',
  `status` VARCHAR(16) NOT NULL DEFAULT 'success' COMMENT 'Result: success (business ok), failed (business exception, see error_msg)',
  `error_msg` VARCHAR(500) DEFAULT NULL COMMENT 'Failure summary (exception type: message, no stack trace)',
  `request_method` VARCHAR(16) DEFAULT NULL COMMENT 'Request method (GET/POST); empty for cron and other non-HTTP triggers',
  `request_uri` VARCHAR(256) DEFAULT NULL COMMENT 'Request URI, maps the audit record back to the API endpoint',
  `duration_ms` BIGINT DEFAULT NULL COMMENT 'Business method duration (ms); empty when no manual instrumentation',
  `before_snapshot` TEXT DEFAULT NULL COMMENT 'Before-change snapshot (filled only when the instrumentation point already holds the old value)',
  `after_snapshot` TEXT DEFAULT NULL COMMENT 'After-change snapshot, corresponds to before_snapshot',
  `instance_id` VARCHAR(160) DEFAULT NULL COMMENT 'Source platform instance identity (hostname#pid#startup UUID), locates the writer among multiple instances',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  PRIMARY KEY (`id`),
  KEY `idx_action` (`action`),
  KEY `idx_target` (`target_type`, `target_id`),
  KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Operation audit log';

-- ================================================================================================================
-- API tokens (personal OpenAPI tokens, stored as hashes - never plaintext)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_api_token` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `user_id` BIGINT NOT NULL COMMENT 'Owning user ID',
  `account` VARCHAR(64) DEFAULT NULL COMMENT 'Owning account (snapshot for list display)',
  `name` VARCHAR(64) NOT NULL COMMENT 'Token name (purpose note)',
  `token_prefix` VARCHAR(16) DEFAULT NULL COMMENT 'Plaintext prefix (for display/recognition)',
  `token_hash` CHAR(64) NOT NULL COMMENT 'SHA-256 hash (hex)',
  `scope` VARCHAR(1024) DEFAULT NULL COMMENT 'Granted permission points (comma-separated; empty = login identity only)',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-revoked',
  `expires_at` DATETIME DEFAULT NULL COMMENT 'Expiration time (NULL = never expires)',
  `last_used_at` DATETIME DEFAULT NULL COMMENT 'Last used at (throttled updates)',
  `last_used_ip` VARCHAR(64) DEFAULT NULL COMMENT 'Last used IP',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_token_hash` (`token_hash`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='API tokens (OpenAPI credentials)';

-- ================================================================================================================
-- Service orchestration groups (ordered serial releases inside a group; run state advanced by
-- a background poller)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_group` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `name` VARCHAR(64) NOT NULL COMMENT 'Group name (unique)',
  `remark` VARCHAR(256) DEFAULT NULL COMMENT 'Remark',
  `items` TEXT DEFAULT NULL COMMENT 'Ordered service list (JSON array [{serviceId,serverId,tag,serviceName,serverName}])',
  `fail_policy` VARCHAR(16) DEFAULT 'abort' COMMENT 'Failure policy: abort-stop remaining, continue-skip failure and proceed',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Service orchestration groups (serial releases within a group)';

CREATE TABLE IF NOT EXISTS `t_deploy_group_run` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `group_id` BIGINT NOT NULL COMMENT 'Group ID',
  `group_name` VARCHAR(64) DEFAULT NULL COMMENT 'Group name (snapshot, keeps history accurate after group deletion)',
  `status` VARCHAR(16) NOT NULL DEFAULT 'running' COMMENT 'Status: running / success (all ok) / failed (aborted)',
  `current_index` INT NOT NULL DEFAULT 0 COMMENT 'Index of the service currently being released (0-based, into items_snapshot)',
  `items_snapshot` TEXT DEFAULT NULL COMMENT 'Group service snapshot at release time (JSON array, protects an in-flight release from config changes)',
  `task_ids` TEXT DEFAULT NULL COMMENT 'Deploy task ID per service (JSON array, aligned with items_snapshot)',
  `error_msg` VARCHAR(1024) DEFAULT NULL COMMENT 'Failure reason',
  `trigger_by` VARCHAR(64) DEFAULT NULL COMMENT 'Triggered by',
  `start_time` DATETIME DEFAULT NULL COMMENT 'Start time',
  `end_time` DATETIME DEFAULT NULL COMMENT 'End time',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  PRIMARY KEY (`id`),
  KEY `idx_group` (`group_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Orchestration group release runs';

-- ================================================================================================================
-- Environment dimension (environment definitions / service-per-environment config /
-- server & task environment ownership)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_env` (
  `id` BIGINT NOT NULL COMMENT 'Primary key (preset dev=1 staging=2 prod=3)',
  `code` VARCHAR(32) NOT NULL COMMENT 'Environment code (unique, e.g. dev/staging/prod)',
  `name` VARCHAR(64) NOT NULL COMMENT 'Environment name',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT 'Display order',
  `promote_from` BIGINT DEFAULT NULL COMMENT 'Promotion source environment ID (NULL = directly deployable; serial promotion chain)',
  `require_approval` TINYINT NOT NULL DEFAULT 0 COMMENT 'Force approval for deploys into this environment: 1-yes 0-no',
  `window_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT 'Release window switch: 1-on 0-off',
  `window_start` TIME DEFAULT NULL COMMENT 'Window start (inclusive)',
  `window_end` TIME DEFAULT NULL COMMENT 'Window end (inclusive)',
  `window_days` VARCHAR(32) DEFAULT NULL COMMENT 'Window days (1-Mon...7-Sun, comma-separated, empty = every day)',
  `frozen` TINYINT NOT NULL DEFAULT 0 COMMENT 'Freeze period: 1-frozen (no new deploys) 0-normal',
  `frozen_reason` VARCHAR(255) DEFAULT NULL COMMENT 'Freeze reason',
  `freeze_until` DATETIME DEFAULT NULL COMMENT 'Auto-unfreeze time (NULL = manual unfreeze)',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy environments (dev/staging/prod etc.)';

CREATE TABLE IF NOT EXISTS `t_deploy_service_env` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `service_id` BIGINT NOT NULL COMMENT 'Service ID',
  `env_id` BIGINT NOT NULL COMMENT 'Environment ID',
  `server_id` BIGINT NOT NULL COMMENT 'Deploy target server ID for this environment',
  `tag` VARCHAR(64) DEFAULT NULL COMMENT 'Image tag for this environment (empty = service default tag)',
  `profile` VARCHAR(32) DEFAULT NULL COMMENT 'Spring profile for this environment (empty = reuse the server .env)',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_service_env` (`service_id`,`env_id`),
  KEY `idx_env` (`env_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Service-per-environment deploy config';

-- Preset environments (dev/staging/prod, serial promotion chain prod<-staging<-dev; skipped when present)
INSERT INTO `t_deploy_env` (`id`, `code`, `name`, `sort_order`, `promote_from`, `status`)
SELECT 1, 'dev', 'Development', 1, NULL, 1 FROM DUAL
WHERE NOT EXISTS(SELECT 1 FROM `t_deploy_env` WHERE `code` = 'dev');

INSERT INTO `t_deploy_env` (`id`, `code`, `name`, `sort_order`, `promote_from`, `status`)
SELECT 2, 'staging', 'Staging', 2, 1, 1 FROM DUAL
WHERE NOT EXISTS(SELECT 1 FROM `t_deploy_env` WHERE `code` = 'staging');

INSERT INTO `t_deploy_env` (`id`, `code`, `name`, `sort_order`, `promote_from`, `status`)
SELECT 3, 'prod', 'Production', 3, 2, 1 FROM DUAL
WHERE NOT EXISTS(SELECT 1 FROM `t_deploy_env` WHERE `code` = 'prod');

-- ================================================================================================================
-- Platform users (RBAC). No users are seeded on purpose - see the script header.
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_user` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `account` VARCHAR(64) NOT NULL COMMENT 'Login account (unique)',
  `password` VARCHAR(128) NOT NULL COMMENT 'Password digest: BCrypt over the frontend-submitted sha256 digest ($2a$ prefix, 60 chars, with headroom)',
  `nickname` VARCHAR(64) NOT NULL COMMENT 'Nickname/full name',
  `role_ids` VARCHAR(512) DEFAULT NULL COMMENT 'Role ID set, comma-separated',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `last_login_at` DATETIME DEFAULT NULL COMMENT 'Last login at',
  `token_invalid_before` DATETIME DEFAULT NULL COMMENT 'Session invalidation point: tokens with iat earlier than this are rejected (written on logout/password change/reset); NULL = never invalidated',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_account` (`account`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Platform users (RBAC)';

CREATE TABLE IF NOT EXISTS `t_deploy_role` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `code` VARCHAR(64) NOT NULL COMMENT 'Role code (unique, e.g. admin/operator/viewer)',
  `name` VARCHAR(64) NOT NULL COMMENT 'Role name',
  `permissions` TEXT DEFAULT NULL COMMENT 'Permission points, comma-separated; * means all permissions',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_code` (`code`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Platform roles (RBAC)';

-- ================================================================================================================
-- Global notification channels
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_notify_channel` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `name` VARCHAR(64) NOT NULL COMMENT 'Channel name (e.g. Ops group / Alert group)',
  `type` VARCHAR(32) NOT NULL COMMENT 'Channel type: dingtalk/wecom/feishu/slack/email/webhook',
  `config` TEXT DEFAULT NULL COMMENT 'Channel params JSON (webhook/secret/SMTP etc., sensitive values encrypted, TEXT for variable ciphertext length)',
  `template` VARCHAR(2000) DEFAULT NULL COMMENT 'Deploy notification template (supports ${serviceName}/${status}/${taskId}/${tag}/${triggerBy}/${cost}/${error}/${time}; NULL = default template)',
  `receive_alert` TINYINT NOT NULL DEFAULT 0 COMMENT 'Receive alert event pushes (patrol failures/threshold alerts): 1-yes 0-no',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT 'Status: 1-enabled 0-disabled',
  `remark` VARCHAR(255) DEFAULT NULL COMMENT 'Remark',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  KEY `idx_status_alert` (`status`, `receive_alert`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Global notification channels';

-- ================================================================================================================
-- Monitor threshold alert rules and records
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_alert_rule` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `server_id` BIGINT NOT NULL DEFAULT 0 COMMENT 'Server ID (0 = all servers)',
  `metric` VARCHAR(16) NOT NULL COMMENT 'Metric: cpu / mem / disk / load',
  `comparator` VARCHAR(4) NOT NULL DEFAULT 'gt' COMMENT 'Comparator: gt-greater than, lt-less than',
  `threshold` DOUBLE NOT NULL COMMENT 'Threshold (absolute value for load, percentage for the rest)',
  `cooldown_minutes` INT NOT NULL DEFAULT 30 COMMENT 'Cooldown (minutes); the same rule does not alert repeatedly during cooldown',
  `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT 'Enabled: 1-yes 0-no',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  KEY `idx_server_metric` (`server_id`, `metric`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Monitor threshold alert rules';

CREATE TABLE IF NOT EXISTS `t_deploy_alert_log` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `rule_id` BIGINT NOT NULL COMMENT 'Matched rule ID',
  `server_id` BIGINT NOT NULL COMMENT 'Server ID',
  `server_name` VARCHAR(128) DEFAULT NULL COMMENT 'Server name (snapshot, keeps history accurate after server deletion)',
  `metric` VARCHAR(16) NOT NULL COMMENT 'Metric: cpu/mem/disk/load, patrol-health patrol alert',
  `comparator` VARCHAR(4) NOT NULL COMMENT 'Comparator snapshot',
  `threshold` DOUBLE NOT NULL COMMENT 'Threshold snapshot',
  `actual_value` DOUBLE DEFAULT NULL COMMENT 'Actual value at trigger time',
  `message` VARCHAR(500) DEFAULT NULL COMMENT 'Alert description (truncated to 500 chars before persisting)',
  `notified` TINYINT NOT NULL DEFAULT 0 COMMENT 'Notification pushed: 1-yes 0-no',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Alert time',
  PRIMARY KEY (`id`),
  KEY `idx_rule_time` (`rule_id`, `created_at`),
  KEY `idx_server_time` (`server_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Monitor threshold alert records';

-- ================================================================================================================
-- Server resource metric history (scheduled/manual collection snapshots)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_metric` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `server_id` BIGINT NOT NULL COMMENT 'Server ID',
  `cpu_percent` DOUBLE DEFAULT NULL COMMENT 'CPU usage (%)',
  `mem_total` BIGINT DEFAULT NULL COMMENT 'Total memory (bytes)',
  `mem_used` BIGINT DEFAULT NULL COMMENT 'Used memory (bytes)',
  `mem_percent` DOUBLE DEFAULT NULL COMMENT 'Memory usage (%)',
  `disk_total` BIGINT DEFAULT NULL COMMENT 'Total disk (bytes, root partition)',
  `disk_used` BIGINT DEFAULT NULL COMMENT 'Used disk (bytes, root partition)',
  `disk_percent` DOUBLE DEFAULT NULL COMMENT 'Disk usage (%)',
  `load_avg` DOUBLE DEFAULT NULL COMMENT '1-minute load average',
  `cpu_cores` INT DEFAULT NULL COMMENT 'CPU logical cores (for load saturation conversion)',
  `cpu_model` VARCHAR(255) DEFAULT NULL COMMENT 'CPU model (/proc/cpuinfo model name, truncated to 255)',
  `cpu_mhz` DOUBLE DEFAULT NULL COMMENT 'Current CPU frequency (MHz)',
  `os` VARCHAR(32) DEFAULT NULL COMMENT 'OS identifier (Linux/Darwin etc.)',
  `collected_at` DATETIME NOT NULL COMMENT 'Collected at',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  PRIMARY KEY (`id`),
  KEY `idx_server_time` (`server_id`, `collected_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Server resource metrics';

-- ================================================================================================================
-- Service health patrol results
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_health_patrol` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `service_id` BIGINT NOT NULL COMMENT 'Service ID',
  `service_name` VARCHAR(128) DEFAULT NULL COMMENT 'Service name (snapshot)',
  `server_id` BIGINT DEFAULT NULL COMMENT 'Deploy server ID',
  `server_name` VARCHAR(128) DEFAULT NULL COMMENT 'Deploy server name (snapshot)',
  `status` VARCHAR(16) NOT NULL COMMENT 'Result: healthy / unhealthy / skipped',
  `message` VARCHAR(500) DEFAULT NULL COMMENT 'Patrol note (failure/skip reason, truncated to 480 chars before persisting)',
  `cost_ms` BIGINT DEFAULT NULL COMMENT 'Probe duration (ms)',
  `checked_at` DATETIME NOT NULL COMMENT 'Patrol time',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  PRIMARY KEY (`id`),
  KEY `idx_service_time` (`service_id`, `checked_at`),
  KEY `idx_time` (`checked_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Service health patrol results';

-- ================================================================================================================
-- Trigger log (webhook/cron/manual trigger trace)
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_trigger_log` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `source` VARCHAR(16) NOT NULL COMMENT 'Trigger source: webhook / cron / manual',
  `service_id` BIGINT DEFAULT NULL COMMENT 'Service ID',
  `service_name` VARCHAR(128) DEFAULT NULL COMMENT 'Service name (snapshot)',
  `branch` VARCHAR(255) DEFAULT NULL COMMENT 'Trigger branch/tag (webhook event ref; empty otherwise)',
  `result` VARCHAR(16) NOT NULL COMMENT 'Result: success (task created) / skipped / failed',
  `message` VARCHAR(512) DEFAULT NULL COMMENT 'Result note (failure/skip reason or success message, truncated to 500 chars before persisting)',
  `task_id` BIGINT DEFAULT NULL COMMENT 'Linked deploy task ID (set when a task was created)',
  `trigger_by` VARCHAR(128) DEFAULT NULL COMMENT 'Triggered by / trigger identity',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  PRIMARY KEY (`id`),
  KEY `idx_service` (`service_id`),
  KEY `idx_created_at` (`created_at`),
  KEY `idx_source_result` (`source`, `result`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Trigger log (webhook/cron/manual traces)';

-- ================================================================================================================
-- Deploy mutex lease (multi-instance safety): per-service mutual exclusion enforced in the DB
--
-- service_key matches the engine mutexKey (serverId:serviceName). Acquisition uses
-- INSERT ... ON DUPLICATE KEY UPDATE with conditional renewal (only when the old lease has
-- expired); release/renewal matches on service_key + task_id to avoid deleting a newer lease.
-- cancel_requested is an attached flag: a cross-instance cancel request sets it on any
-- instance, and the owner instance executes the cancel during its watchdog polling.
-- ================================================================================================================
CREATE TABLE IF NOT EXISTS `t_deploy_lease` (
  `id` BIGINT NOT NULL COMMENT 'Primary key, snowflake',
  `service_key` VARCHAR(128) NOT NULL COMMENT 'Mutex key: serverId:serviceName, matches the engine mutexKey',
  `task_id` BIGINT NOT NULL COMMENT 'ID of the task currently holding the lease',
  `instance_id` VARCHAR(160) NOT NULL COMMENT 'Owner instance identity: hostname + pid + startup UUID',
  `lease_expire_at` DATETIME NOT NULL COMMENT 'Lease expiry, renewed by the owner heartbeat; expired = owner lost, can be preempted',
  `cancel_requested` TINYINT NOT NULL DEFAULT 0 COMMENT 'Cross-instance cancel flag: 1 = the owner instance polls and executes the cancel',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_service_key` (`service_key`),
  KEY `idx_task_id` (`task_id`),
  KEY `idx_instance_expire` (`instance_id`, `lease_expire_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Deploy task mutex leases (multi-instance safe)';
