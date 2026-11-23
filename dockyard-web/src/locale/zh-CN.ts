import localeLogin from '@/views/login/locale/zh-CN';

import locale403 from '@/views/exception/403/locale/zh-CN';
import locale404 from '@/views/exception/404/locale/zh-CN';
import locale500 from '@/views/exception/500/locale/zh-CN';

import localeWorkplace from '@/views/dashboard/workplace/locale/zh-CN';

import localeServer from '@/views/server/locale/zh-CN';
import localeService from '@/views/service/locale/zh-CN';
import localeCredential from '@/views/credential/locale/zh-CN';
import localeToolchain from '@/views/toolchain/locale/zh-CN';
import localeDeploy from '@/views/deploy/locale/zh-CN';
import localeAudit from '@/views/audit/locale/zh-CN';
import localeTrigger from '@/views/trigger/locale/zh-CN';
import localeSystemUser from '@/views/system/user/locale/zh-CN';
import localeSystemRole from '@/views/system/role/locale/zh-CN';
import localeSystemConfig from '@/views/system/config/locale/zh-CN';
import localeSystemNotify from '@/views/system/notify/locale/zh-CN';
import localeAccountToken from '@/views/account/locale/zh-CN';
import localeGroup from '@/views/group/locale/zh-CN';
import localeEnv from '@/views/env/locale/zh-CN';
import localeAbout from '@/views/about/locale/zh-CN';
import localeRepo from '@/views/repo/locale/zh-CN';

/** simple end */
import localeSettings from './zh-CN/settings';

export default {
  // 菜单
  'menu.dashboard': '部署总览',
  'menu.dashboard.workplace': '部署总览',
  'menu.server': '服务器管理',
  'menu.server.list': '服务器列表',
  'menu.server.toolchain': '构建环境',
  'menu.server.credential': '凭据管理',
  'menu.service': '服务管理',
  'menu.service.list': '服务列表',
  'menu.deploy': '部署任务',
  'menu.deploy.list': '任务列表',
  'menu.deploy.approvals': '审批中心',
  'menu.deploy.report': '效能报表',
  'menu.deploy.group': '编排组',
  'menu.deploy.trigger': '触发器',
  'menu.deploy.status': '服务状态',
  'menu.audit': '审计日志',
  'menu.audit.list': '操作审计',
  'menu.system': '系统管理',
  'menu.system.user': '用户管理',
  'menu.system.role': '角色管理',
  'menu.system.config': '配置导入导出',
  'menu.system.env': '环境管理',
  'menu.system.notify': '通知渠道',
  'menu.account': '个人中心',
  'menu.account.token': 'API Token',
  'menu.exception': '异常页面',
  'menu.about': '关于',
  'menu.repo': '源码管理',

  // 通用
  'common.search': '查询',
  'common.reset': '重置',
  'common.detail': '详情',
  'common.status': '状态',
  'common.operation': '操作',
  'common.createdAt': '创建时间',
  'common.updatedAt': '更新时间',
  'common.retry': '重试',
  'common.backHome': '返回首页',

  // 请求层：HTTP 兜底文案（后端返回 msg 时优先用后端文案）
  'http.requestError': '请求异常',
  'http.badRequest': '请求参数错误',
  'http.forbidden': '拒绝访问',
  'http.notFound': '请求地址不存在',
  'http.serverError': '服务器内部错误',
  'http.badGateway': '网关错误',
  'http.serviceUnavailable': '服务不可用',
  'http.gatewayTimeout': '网关超时',
  'http.failed': '请求失败 ({status})',
  'http.networkError': '网络错误，请检查网络连接',
  'http.retryNotice': '网络异常，正在重试',

  // 布局
  'layout.userInfo': '个人信息',
  'layout.logout': '退出登录',
  'layout.account': '账号',
  'layout.nickname': '昵称',
  'layout.defaultUser': '用户',
  'layout.logoutConfirm': '你好 {name}，确认退出登录吗？',
  'layout.confirm': '确认',
  'layout.cancel': '取消',
  'layout.themeDark': '切换到暗色主题',
  'layout.themeLight': '切换到亮色主题',
  'layout.language': '切换语言',
  'layout.approvalEntry': '审批中心',
  'layout.localeChanged': '语言已切换',

  // 个人信息
  'layout.profile.role': '角色',
  'layout.profile.permissions': '权限',
  'layout.profile.permissionCount': '{count} 项',
  'layout.profile.allPermissions': '全部权限',
  'layout.profile.lastLogin': '最后登录',
  'layout.profile.superAdmin': '超级管理员',
  'layout.profile.enabled': '已启用',
  'layout.profile.disabled': '已禁用',
  'layout.profile.copy': '复制账号',
  'layout.profile.copied': '账号已复制',
  'layout.profile.copyFailed': '复制失败，请手动选择',
  'layout.profile.refresh': '刷新',
  'layout.profile.editNickname': '修改昵称',
  'layout.profile.changePassword': '修改密码',
  'layout.apiToken': 'API Token',
  'layout.profile.hint': '账号与角色由管理员分配，如需调整请联系管理员',
  'layout.profile.nicknameTitle': '修改昵称',
  'layout.profile.nicknameLabel': '新昵称',
  'layout.profile.nicknamePlaceholder': '请输入昵称（最长 64 字符）',
  'layout.profile.nicknameRequired': '请输入昵称',
  'layout.profile.nicknameMax': '昵称最长 64 字符',
  'layout.profile.nicknameUpdated': '昵称已更新',
  'layout.profile.passwordTitle': '修改密码',
  'layout.profile.oldPassword': '原密码',
  'layout.profile.newPassword': '新密码',
  'layout.profile.confirmPassword': '确认新密码',
  'layout.profile.oldPasswordPlaceholder': '请输入原密码',
  'layout.profile.newPasswordPlaceholder': '请输入新密码（6-32 位）',
  'layout.profile.confirmPasswordPlaceholder': '请再次输入新密码',
  'layout.profile.oldPasswordRequired': '请输入原密码',
  'layout.profile.newPasswordRequired': '请输入新密码',
  'layout.profile.confirmPasswordRequired': '请再次输入新密码',
  'layout.profile.passwordLength': '密码长度需为 6-32 位',
  'layout.profile.passwordSame': '新密码不能与原密码相同',
  'layout.profile.passwordMismatch': '两次输入的新密码不一致',
  'layout.profile.passwordUpdated': '密码已修改，需使用新密码重新登录',

  // 通知中心
  'layout.notice.title': '通知中心',
  'layout.notice.refresh': '刷新',
  'layout.notice.markAllRead': '全部已读',
  'layout.notice.detail': '消息详情',
  'layout.notice.status': '任务状态',
  'layout.notice.service': '服务',
  'layout.notice.server': '服务器',
  'layout.notice.action': '部署动作',
  'layout.notice.version': '镜像版本',
  'layout.notice.trigger': '触发方式 / 触发人',
  'layout.notice.cost': '耗时',
  'layout.notice.createdAt': '创建时间',
  'layout.notice.startedAt': '开始时间',
  'layout.notice.endedAt': '结束时间',
  'layout.notice.errorReason': '失败原因',
  'layout.notice.viewTask': '查看任务',
  'layout.notice.close': '关闭',
  'layout.notice.empty': '暂无待处理通知',
  'layout.notice.viewAll': '查看全部任务',
  'layout.notice.approval': '待审批',
  'layout.notice.failed': '部署失败',
  'layout.notice.success': '部署成功',

  // 危险操作输入确认
  'components.confirmInput.title': '危险操作确认',
  'components.confirmInput.keyword':
    '该操作不可轻易撤销，请输入 {keyword} 以确认',
  'components.confirmInput.placeholder': '输入确认文本',

  // 命令面板（Ctrl/Cmd + K）
  'commandPalette.trigger': '命令面板',
  'commandPalette.placeholder': '搜索页面或执行操作…',
  'commandPalette.empty': '无匹配结果',
  'commandPalette.group.pages': '页面导航',
  'commandPalette.group.actions': '快速操作',
  'commandPalette.group.entity': '搜索匹配',
  'commandPalette.action.home': '返回首页',
  'commandPalette.action.theme': '切换主题',
  'commandPalette.action.shortcuts': '快捷键说明',
  'commandPalette.shortcut.palette': '命令面板',
  'commandPalette.shortcut.deploy': '新建部署',
  'commandPalette.shortcut.refresh': '刷新当前页数据',
  'commandPalette.shortcut.notice': '打开通知中心',
  'commandPalette.shortcut.tab': '切换到第 N 个标签页',
  'commandPalette.action.deploy': '发起部署',
  'commandPalette.action.monitor': '跳转服务器监控',
  'commandPalette.action.report': '打开部署报表',
  'commandPalette.action.approvals': '打开部署审批',
  'commandPalette.action.createService': '新建服务',
  'commandPalette.entity.task': '任务',
  'commandPalette.entity.service': '服务',
  'commandPalette.entity.server': '服务器',
  'commandPalette.hint': '↑↓ 选择 · Enter 打开 · Esc 关闭',

  // 新手引导
  'tour.next': '下一步',
  'tour.prev': '上一步',
  'tour.done': '完成',
  'tour.replay': '新手引导',

  // 表格列设置
  'tableColumn.setting': '列设置',
  'tableColumn.button': '列',
  'tableColumn.reset': '恢复默认',
  'tableColumn.density': '表格密度',
  'tableColumn.densityMini': '紧凑',
  'tableColumn.densitySmall': '较小',
  'tableColumn.densityMedium': '标准',
  'tableColumn.densityLarge': '宽松',

  // 多标签页
  'tabBar.reload': '重新加载',
  'tabBar.closeCurrent': '关闭当前标签页',
  'tabBar.closeLeft': '关闭左侧标签页',
  'tabBar.closeRight': '关闭右侧标签页',
  'tabBar.closeOthers': '关闭其它标签页',
  'tabBar.closeAll': '关闭全部标签页',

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
