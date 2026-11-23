export interface UserState {
  account?: string; // 账号
  name?: string; // 昵称（对应后端 nickname）
  roles: string[]; // 角色编码列表（仅展示，不参与授权判定）
  permissions: string[]; // 权限点列表（含 '*' 表示全部权限）
  /**
   * /auth/info 是否已拉取成功。
   * 不能用 roles.length 代替：未分配角色的账号 roles 恒为空，会在每次导航时重复请求。
   */
  infoLoaded: boolean;
}
