package com.dockyard.server.common.auth;

/**
 * Thread-local holder for the current authenticated identity.
 * Populated by the token interceptor after a token passes validation and
 * cleared in {@code afterCompletion} to avoid leaking state across requests.
 */
public class UserContext {

    private static final ThreadLocal<AuthTokenInfo> CONTEXT = new ThreadLocal<>();

    /** Store the authenticated identity for the current request */
    public static void set(AuthTokenInfo info) {
        CONTEXT.set(info);
    }

    /** @return the current identity, or null when not authenticated */
    public static AuthTokenInfo get() {
        return CONTEXT.get();
    }

    /** @return current user ID, or null when not authenticated */
    public static Long getUserId() {
        AuthTokenInfo info = CONTEXT.get();
        return info != null ? info.getUserId() : null;
    }

    /** @return current account, or null when not authenticated */
    public static String getAccount() {
        AuthTokenInfo info = CONTEXT.get();
        return info != null ? info.getAccount() : null;
    }

    /** @return current client type, or null when not authenticated */
    public static String getClientType() {
        AuthTokenInfo info = CONTEXT.get();
        return info != null ? info.getClientType() : null;
    }

    /** @return current nickname, or null when not authenticated */
    public static String getNickname() {
        AuthTokenInfo info = CONTEXT.get();
        return info != null ? info.getNickname() : null;
    }

    /** @return current user status (1 active / 2 disabled), or null when not authenticated */
    public static Integer getStatus() {
        AuthTokenInfo info = CONTEXT.get();
        return info != null ? info.getStatus() : null;
    }

    /** @return true when an identity is bound to the current thread */
    public static boolean isLogin() {
        return CONTEXT.get() != null;
    }

    /** Must be called at the end of each request to prevent thread-local leaks */
    public static void clear() {
        CONTEXT.remove();
    }
}
