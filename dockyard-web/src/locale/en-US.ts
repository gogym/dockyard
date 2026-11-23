import localeLogin from '@/views/login/locale/en-US';

import locale403 from '@/views/exception/403/locale/en-US';
import locale404 from '@/views/exception/404/locale/en-US';
import locale500 from '@/views/exception/500/locale/en-US';

import localeWorkplace from '@/views/dashboard/workplace/locale/en-US';

import localeServer from '@/views/server/locale/en-US';
import localeService from '@/views/service/locale/en-US';
import localeCredential from '@/views/credential/locale/en-US';
import localeToolchain from '@/views/toolchain/locale/en-US';
import localeDeploy from '@/views/deploy/locale/en-US';
import localeAudit from '@/views/audit/locale/en-US';
import localeTrigger from '@/views/trigger/locale/en-US';
import localeSystemUser from '@/views/system/user/locale/en-US';
import localeSystemRole from '@/views/system/role/locale/en-US';
import localeSystemConfig from '@/views/system/config/locale/en-US';
import localeSystemNotify from '@/views/system/notify/locale/en-US';
import localeAccountToken from '@/views/account/locale/en-US';
import localeGroup from '@/views/group/locale/en-US';
import localeEnv from '@/views/env/locale/en-US';
import localeAbout from '@/views/about/locale/en-US';
import localeRepo from '@/views/repo/locale/en-US';

/** simple end */
import localeSettings from './en-US/settings';

export default {
  // Menu
  'menu.dashboard': 'Deploy Overview',
  'menu.dashboard.workplace': 'Deploy Overview',
  'menu.server': 'Servers',
  'menu.server.list': 'Server List',
  'menu.server.toolchain': 'Build Environment',
  'menu.server.credential': 'Credentials',
  'menu.service': 'Services',
  'menu.service.list': 'Service List',
  'menu.deploy': 'Deploy Tasks',
  'menu.deploy.list': 'Task List',
  'menu.deploy.approvals': 'Approvals',
  'menu.deploy.report': 'Efficiency Report',
  'menu.deploy.group': 'Groups',
  'menu.deploy.trigger': 'Triggers',
  'menu.deploy.status': 'Service Status',
  'menu.audit': 'Audit Log',
  'menu.audit.list': 'Audit List',
  'menu.system': 'System',
  'menu.system.user': 'Users',
  'menu.system.role': 'Roles',
  'menu.system.config': 'Config Import/Export',
  'menu.system.env': 'Environments',
  'menu.system.notify': 'Notify Channels',
  'menu.account': 'Account',
  'menu.account.token': 'API Token',
  'menu.exception': 'Exception',
  'menu.about': 'About',
  'menu.repo': 'Source',

  // Common
  'common.search': 'Search',
  'common.reset': 'Reset',
  'common.detail': 'Detail',
  'common.status': 'Status',
  'common.operation': 'Operation',
  'common.createdAt': 'Created At',
  'common.updatedAt': 'Updated At',
  'common.retry': 'Retry',
  'common.backHome': 'Back to Home',

  // Request layer: HTTP fallback texts (backend msg wins when present)
  'http.requestError': 'Request error',
  'http.badRequest': 'Invalid request parameters',
  'http.forbidden': 'Access denied',
  'http.notFound': 'Resource not found',
  'http.serverError': 'Internal server error',
  'http.badGateway': 'Bad gateway',
  'http.serviceUnavailable': 'Service unavailable',
  'http.gatewayTimeout': 'Gateway timeout',
  'http.failed': 'Request failed ({status})',
  'http.networkError': 'Network error, please check your connection',
  'http.retryNotice': 'Network issue, retrying',

  // Layout
  'layout.userInfo': 'Profile',
  'layout.logout': 'Sign Out',
  'layout.account': 'Account',
  'layout.nickname': 'Nickname',
  'layout.defaultUser': 'User',
  'layout.logoutConfirm': 'Hi {name}, are you sure you want to sign out?',
  'layout.confirm': 'Confirm',
  'layout.cancel': 'Cancel',
  'layout.themeDark': 'Switch to dark theme',
  'layout.themeLight': 'Switch to light theme',
  'layout.language': 'Switch language',
  'layout.approvalEntry': 'Approval Center',
  'layout.localeChanged': 'Language switched',

  // Profile
  'layout.profile.role': 'Role',
  'layout.profile.permissions': 'Permissions',
  'layout.profile.permissionCount': '{count} items',
  'layout.profile.allPermissions': 'All permissions',
  'layout.profile.lastLogin': 'Last Sign In',
  'layout.profile.superAdmin': 'Super Admin',
  'layout.profile.enabled': 'Enabled',
  'layout.profile.disabled': 'Disabled',
  'layout.profile.copy': 'Copy account',
  'layout.profile.copied': 'Account copied',
  'layout.profile.copyFailed': 'Copy failed, please select manually',
  'layout.profile.refresh': 'Refresh',
  'layout.profile.editNickname': 'Edit Nickname',
  'layout.profile.changePassword': 'Change Password',
  'layout.apiToken': 'API Token',
  'layout.profile.hint': 'Account and roles are assigned by the administrator',
  'layout.profile.nicknameTitle': 'Edit Nickname',
  'layout.profile.nicknameLabel': 'New Nickname',
  'layout.profile.nicknamePlaceholder': 'Enter a nickname (max 64 characters)',
  'layout.profile.nicknameRequired': 'Please enter a nickname',
  'layout.profile.nicknameMax': 'Nickname can be at most 64 characters',
  'layout.profile.nicknameUpdated': 'Nickname updated',
  'layout.profile.passwordTitle': 'Change Password',
  'layout.profile.oldPassword': 'Current Password',
  'layout.profile.newPassword': 'New Password',
  'layout.profile.confirmPassword': 'Confirm Password',
  'layout.profile.oldPasswordPlaceholder': 'Enter current password',
  'layout.profile.newPasswordPlaceholder':
    'Enter new password (6-32 characters)',
  'layout.profile.confirmPasswordPlaceholder': 'Enter new password again',
  'layout.profile.oldPasswordRequired': 'Please enter current password',
  'layout.profile.newPasswordRequired': 'Please enter new password',
  'layout.profile.confirmPasswordRequired': 'Please confirm new password',
  'layout.profile.passwordLength': 'Password must be 6-32 characters',
  'layout.profile.passwordSame': 'New password must differ from current one',
  'layout.profile.passwordMismatch': 'The two passwords do not match',
  'layout.profile.passwordUpdated': 'Password changed, please sign in again',

  // Notification center
  'layout.notice.title': 'Notifications',
  'layout.notice.refresh': 'Refresh',
  'layout.notice.markAllRead': 'Mark all read',
  'layout.notice.detail': 'Message Detail',
  'layout.notice.status': 'Task Status',
  'layout.notice.service': 'Service',
  'layout.notice.server': 'Server',
  'layout.notice.action': 'Action',
  'layout.notice.version': 'Image Tag',
  'layout.notice.trigger': 'Trigger / By',
  'layout.notice.cost': 'Duration',
  'layout.notice.createdAt': 'Created At',
  'layout.notice.startedAt': 'Start Time',
  'layout.notice.endedAt': 'End Time',
  'layout.notice.errorReason': 'Failure Reason',
  'layout.notice.viewTask': 'View Task',
  'layout.notice.close': 'Close',
  'layout.notice.empty': 'No pending notifications',
  'layout.notice.viewAll': 'View all tasks',
  'layout.notice.approval': 'Pending Approval',
  'layout.notice.failed': 'Deploy Failed',
  'layout.notice.success': 'Deploy Success',

  // Dangerous operation input confirmation
  'components.confirmInput.title': 'Confirm Dangerous Action',
  'components.confirmInput.keyword':
    'This action is hard to undo. Type {keyword} to confirm',
  'components.confirmInput.placeholder': 'Type the confirmation text',

  // Command palette (Ctrl/Cmd + K)
  'commandPalette.trigger': 'Command Palette',
  'commandPalette.placeholder': 'Search pages or run actions…',
  'commandPalette.empty': 'No matching results',
  'commandPalette.group.pages': 'Navigation',
  'commandPalette.group.actions': 'Quick Actions',
  'commandPalette.group.entity': 'Matches',
  'commandPalette.action.home': 'Back to Home',
  'commandPalette.action.theme': 'Toggle theme',
  'commandPalette.action.shortcuts': 'Keyboard Shortcuts',
  'commandPalette.shortcut.palette': 'Command palette',
  'commandPalette.shortcut.deploy': 'New deployment',
  'commandPalette.shortcut.refresh': 'Refresh current page data',
  'commandPalette.shortcut.notice': 'Open notification center',
  'commandPalette.shortcut.tab': 'Switch to the Nth tab',
  'commandPalette.action.deploy': 'New Deployment',
  'commandPalette.action.monitor': 'Open Server Monitor',
  'commandPalette.action.report': 'Open Deploy Report',
  'commandPalette.action.approvals': 'Open Deploy Approvals',
  'commandPalette.action.createService': 'Create Service',
  'commandPalette.entity.task': 'Task',
  'commandPalette.entity.service': 'Service',
  'commandPalette.entity.server': 'Server',
  'commandPalette.hint': '↑↓ select · Enter open · Esc close',

  // Guided tour
  'tour.next': 'Next',
  'tour.prev': 'Back',
  'tour.done': 'Done',
  'tour.replay': 'Guided Tour',

  // Table column setting
  'tableColumn.setting': 'Columns',
  'tableColumn.button': 'Columns',
  'tableColumn.reset': 'Reset',
  'tableColumn.density': 'Table Density',
  'tableColumn.densityMini': 'Compact',
  'tableColumn.densitySmall': 'Small',
  'tableColumn.densityMedium': 'Standard',
  'tableColumn.densityLarge': 'Loose',

  // Tab bar
  'tabBar.reload': 'Reload',
  'tabBar.closeCurrent': 'Close Current Tab',
  'tabBar.closeLeft': 'Close Tabs to the Left',
  'tabBar.closeRight': 'Close Tabs to the Right',
  'tabBar.closeOthers': 'Close Other Tabs',
  'tabBar.closeAll': 'Close All Tabs',

  ...localeSettings,
  ...localeLogin,
  ...localeWorkplace,
  ...localeServer,
  ...localeService,
  ...localeCredential,
  ...localeToolchain,
  ...localeDeploy,
  ...localeAudit,
  ...localeTrigger,
  ...localeSystemUser,
  ...localeSystemRole,
  ...localeSystemConfig,
  ...localeSystemNotify,
  ...localeAccountToken,
  ...localeGroup,
  ...localeEnv,
  ...localeAbout,
  ...localeRepo,
  ...locale403,
  ...locale404,
  ...locale500,
};
