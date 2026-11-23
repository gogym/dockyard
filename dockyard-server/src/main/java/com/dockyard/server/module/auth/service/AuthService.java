package com.dockyard.server.module.auth.service;

import com.dockyard.server.common.auth.AuthTokenInfo;
import com.dockyard.server.common.auth.JwtUtil;
import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.domain.entity.DeployUser;
import com.dockyard.server.domain.dto.req.LoginReq;
import com.dockyard.server.domain.dto.resp.LoginResp;
import cn.hutool.crypto.digest.BCrypt;
import cn.hutool.crypto.digest.DigestUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Admin console login service.
 * <p>
 * Validates against DB users (t_deploy_user) first, with the password being BCrypt of the frontend's
 * sha256 digest; when the DB has no such account, falls back to the config-file super-admin
 * (dockyard.jenkins.login-username / login-password, userId=0), so first-boot initialization and
 * emergency access stay available. Successful login issues a JWT (clientType=jenkins).
 */
@Slf4j
@Service
public class AuthService {

    @Autowired
    private JenkinsProperties jenkinsProperties;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private CaptchaService captchaService;

    @Autowired
    private DeployUserRepository userRepository;

    public LoginResp login(LoginReq req) {
        // Captcha is mandatory: the frontend carries captchaId after the slider is passed, and it is
        // consumed here once to prevent replay. Local dev/E2E smoke can skip it via
        // dockyard.jenkins.captcha-disabled=true (keep false in production)
        if (!jenkinsProperties.isCaptchaDisabled()
                && (req.getCaptchaId() == null || req.getCaptchaId().isBlank()
                || !captchaService.consumeVerified(req.getCaptchaId()))) {
            log.warn("Admin console login captcha check failed, account: {}", req.getAccount());
            throw new IllegalArgumentException("Please complete the slider captcha first");
        }

        DeployUser user = userRepository.findByAccount(req.getAccount());
        if (user != null) {
            return loginByDbUser(user, req);
        }
        // No such account in the DB: fall back to the config-file super-admin
        return loginByConfigAccount(req);
    }

    /**
     * DB-user login: verifies status + BCrypt password (re-hashing the frontend's sha256 digest)
     */
    private LoginResp loginByDbUser(DeployUser user, LoginReq req) {
        if (user.getStatus() == null || user.getStatus() != 1) {
            log.warn("Admin console login failed, account disabled: {}", req.getAccount());
            throw new IllegalArgumentException("Account has been disabled, contact an administrator");
        }
        if (req.getPassword() == null || !BCrypt.checkpw(req.getPassword(), user.getPassword())) {
            log.warn("Admin console login failed, wrong password, account: {}", req.getAccount());
            throw new IllegalArgumentException("Incorrect username or password");
        }
        // Update last-login time (a failure does not block login)
        try {
            DeployUser update = new DeployUser();
            update.setId(user.getId());
            update.setLastLoginAt(LocalDateTime.now());
            userRepository.updateById(update);
        } catch (Exception e) {
            log.warn("Failed to update last login time, userId={}", user.getId(), e);
        }
        AuthTokenInfo tokenInfo = AuthTokenInfo.builder()
                .userId(user.getId())
                .account(user.getAccount())
                .nickname(user.getNickname())
                .clientType("jenkins")
                .status(1)
                .build();
        String token = jwtUtil.generateToken(tokenInfo);
        log.info("DB user login success, userId={} account={}", user.getId(), user.getAccount());
        return LoginResp.builder().token(token).build();
    }

    /**
     * Config-file super-admin fallback login (userId=0, holds all permissions)
     */
    private LoginResp loginByConfigAccount(LoginReq req) {
        // Password check: the frontend sends sha256(plaintext); it is compared against the digest of the
        // config plaintext, avoiding a digest in the config file
        if (!jenkinsProperties.getLoginUsername().equals(req.getAccount())
                || !DigestUtil.sha256Hex(jenkinsProperties.getLoginPassword()).equals(req.getPassword())) {
            log.warn("Admin console login failed, username: {}", req.getAccount());
            throw new IllegalArgumentException("Incorrect username or password");
        }
        AuthTokenInfo tokenInfo = AuthTokenInfo.builder()
                .userId(0L)
                .account(req.getAccount())
                .nickname("Super Admin")
                .clientType("jenkins")
                .status(1)
                .build();
        String token = jwtUtil.generateToken(tokenInfo);
        log.info("Config super-admin login success, account={}", req.getAccount());
        return LoginResp.builder().token(token).build();
    }

    /**
     * Logout: force-invalidates all tokens already issued to the current user.
     * <p>
     * JWT is stateless and this service has no Redis, so {@link JwtUtil#invalidateUserTokens(Long)}
     * can only clear the in-process parse cache and cannot invalidate tokens across instances. The real
     * invalidation baseline lives in t_deploy_user.token_invalid_before (the same mechanism for logout,
     * password change and password reset); {@code JenkinsTokenInterceptor} compares it against each
     * token's iat, and multiple instances sharing one DB share the same baseline. A null userId is
     * treated as already logged out and returns idempotently.
     * <p>
     * The config super-admin (userId=0) has no DB record, so its tokens can only expire naturally
     * (they remain usable within the TTL); daily operations should use DB accounts.
     */
    public void logout(String token, Long userId) {
        if (userId != null && userId != 0L) {
            userRepository.invalidateTokens(userId);
        } else if (userId != null) {
            log.warn("Config super-admin logout cannot invalidate tokens immediately (no DB record); the token stays valid within the TTL");
        }
        if (token != null && !token.isEmpty()) {
            jwtUtil.invalidateToken(token);
        }
        log.info("User logged out, userId={}", userId);
    }
}
