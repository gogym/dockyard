const TOKEN_KEY = 'token';
const TOKEN_EXPIRE_KEY = 'token_expire_in'; // Token 过期时间（秒）

const isLogin = () => {
  return !!localStorage.getItem(TOKEN_KEY);
};

const getToken = () => {
  return localStorage.getItem(TOKEN_KEY);
};

const setToken = (token: string) => {
  localStorage.setItem(TOKEN_KEY, token);
};

const clearToken = () => {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(TOKEN_EXPIRE_KEY);
};

// Token 过期时间管理
const setTokenExpireIn = (expireIn: number) => {
  localStorage.setItem(TOKEN_EXPIRE_KEY, expireIn.toString());
};

const getTokenExpireIn = (): number | null => {
  const val = localStorage.getItem(TOKEN_EXPIRE_KEY);
  return val ? parseInt(val, 10) : null;
};

export { isLogin, getToken, setToken, clearToken, setTokenExpireIn, getTokenExpireIn };
