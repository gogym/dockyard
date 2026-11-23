import { defineStore } from 'pinia';
import type { UserInfo } from '@/api/user';
import type { LoginData } from '@/api/auth';
import { login as userLogin, logout as userLogout } from '@/api/auth';
import { getUserInfo } from '@/api/user';
import {
  setToken,
  clearToken,
  setTokenExpireIn,
  getTokenExpireIn,
} from '@/utils/auth';
import { removeRouteListener } from '@/utils/route-listener';
import { UserState } from './types';

const useUserStore = defineStore('user', {
  state: (): UserState => ({
    account: undefined,
    name: undefined,
    roles: [],
    permissions: [],
    infoLoaded: false,
  }),

  getters: {
    userInfo(state: UserState): UserState {
      return { ...state };
    },
  },

  actions: {
    // Set user's information
    setInfo(partial: Partial<UserState>) {
      this.$patch(partial);
    },

    // Reset user's information
    resetInfo() {
      this.$reset();
    },

    // Get user's information
    async info() {
      const res = await getUserInfo();

      this.setInfo({
        account: res.data.account,
        name: res.data.nickname, // 后端 nickname 映射到 name
        roles: res.data.roles || [],
        permissions: res.data.permissions || [],
        infoLoaded: true,
      });
    },

    // Login
    async login(loginForm: LoginData) {
      try {
        const res = await userLogin(loginForm);
        setToken(res.data.token || '');
        // 后端返回过期时间戳（毫秒），转换为剩余秒数存储
        const remainSeconds = res.data.expiresAt
          ? Math.max(0, Math.round((res.data.expiresAt - Date.now()) / 1000))
          : 0;
        setTokenExpireIn(remainSeconds);
      } catch (err) {
        clearToken();
        throw err;
      }
    },
    logoutCallBack() {
      this.resetInfo();
      clearToken();
      removeRouteListener();
    },
    // Logout
    async logout() {
      try {
        await userLogout();
      } finally {
        this.logoutCallBack();
      }
    },
  },
});

export default useUserStore;
