package com.dockyard.server.module.token.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dockyard.server.common.auth.AuthTokenInfo;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.module.token.repository.ApiTokenRepository;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.module.user.service.PermissionService;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.entity.DeployApiToken;
import com.dockyard.server.domain.entity.DeployUser;
import com.dockyard.server.domain.dto.req.TokenCreateReq;
import com.dockyard.server.domain.dto.resp.TokenCreatedResp;
import com.dockyard.server.domain.dto.resp.TokenResp;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * API Token service: generation, revocation and dual-mode auth verification.
 * <p>
 * The plaintext token is returned once at creation; the server stores only its SHA-256 hash.
 * Authentication looks the token up by hash, checks status/expiry/owning user, fills UserContext,
 * and puts the token's granted scope into a request attribute for the permission interceptor to
 * narrow authority.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApiTokenService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Plaintext token prefix (the interceptor distinguishes JWT from API Token by it) */
    public static final String TOKEN_PREFIX = "dy_";

    /** Request attribute key: API Token granted scope (a Set&lt;String&gt; of permission codes) */
    public static final String SCOPE_ATTR = "API_TOKEN_SCOPE";

    /** Throttle interval for last-used-time updates (ms) */
    private static final long TOUCH_INTERVAL_MS = 60_000L;

    /** Random byte count in the plaintext (32 chars after Base64url) */
    private static final int RANDOM_BYTES = 24;

    /** Max tokens per user (anti-abuse) */
    private static final int MAX_TOKENS_PER_USER = 20;

    /**
     * Default days when no expiry is specified: a long-lived non-expiring token leaks its hash with no
     * time bound, so the "never expires" tier is removed; long-lived credentials require periodic
     * rotation by an admin instead
     */
    private static final int DEFAULT_EXPIRES_DAYS = 90;

    /** Expiry cap in days, preventing a one-off ten-year token */
    private static final int MAX_EXPIRES_DAYS = 365;

    private final ApiTokenRepository tokenRepository;
    private final DeployUserRepository userRepository;
    private final PermissionService permissionService;

    /** Last-used throttle table: tokenId -> last update timestamp */
    private final Map<Long, Long> touchCache = new ConcurrentHashMap<>();

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Tokens owned by the current user
     */
    public List<TokenResp> listMine() {
        Long userId = currentUserId();
        LambdaQueryWrapper<DeployApiToken> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployApiToken::getUserId, userId).orderByDesc(DeployApiToken::getId);
        return tokenRepository.selectList(wrapper).stream().map(ApiTokenService::toResp).toList();
    }

    /**
     * Creates a token (the plaintext is returned only here)
     */
    public TokenCreatedResp create(TokenCreateReq req) {
        Long userId = currentUserId();
        String account = com.dockyard.server.common.auth.UserContext.getAccount();
        Long count = tokenRepository.selectCount(
                new LambdaQueryWrapper<DeployApiToken>().eq(DeployApiToken::getUserId, userId));
        if (count != null && count >= MAX_TOKENS_PER_USER) {
            throw new JenkinsBizException(JenkinsErrorCode.OPERATION_NOT_ALLOWED,
                    "Each user may hold at most " + MAX_TOKENS_PER_USER + " tokens; revoke unused ones first");
        }
        String scope = normalizeScope(req.getScope(), userId);

        byte[] random = new byte[RANDOM_BYTES];
        secureRandom.nextBytes(random);
        String raw = TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(random);

        DeployApiToken token = new DeployApiToken();
        token.setUserId(userId);
        token.setAccount(account);
        token.setName(req.getName().trim());
        token.setTokenPrefix(raw.substring(0, Math.min(raw.length(), 12)));
        token.setTokenHash(sha256Hex(raw));
        token.setScope(scope);
        token.setStatus(1);
        token.setExpiresAt(expiresAt(req.getExpiresDays()));
        token.setCreatedAt(LocalDateTime.now());
        token.setUpdatedAt(LocalDateTime.now());
        tokenRepository.insert(token);
        log.info("Created API token id={} name={} userId={} scope={}", token.getId(), token.getName(), userId, scope);
        return TokenCreatedResp.builder()
                .token(raw)
                .id(token.getId())
                .name(token.getName())
                .tokenPrefix(token.getTokenPrefix())
                .scope(scope)
                .expiresAt(token.getExpiresAt() == null ? null : token.getExpiresAt().format(FMT))
                .build();
    }

    /**
     * Revokes a token (own tokens only)
     */
    public void revoke(Long id) {
        DeployApiToken token = tokenRepository.selectById(id);
        if (token == null) {
            throw new IllegalArgumentException("Token not found: " + id);
        }
        if (!token.getUserId().equals(currentUserId())) {
            throw new IllegalStateException("Only your own tokens can be revoked");
        }
        if (token.getStatus() != null && token.getStatus() == 0) {
            return;
        }
        token.setStatus(0);
        token.setUpdatedAt(LocalDateTime.now());
        tokenRepository.updateById(token);
        log.info("Revoked API token id={} name={} userId={}", token.getId(), token.getName(), token.getUserId());
    }

    /**
     * API Token authentication: verifies hash/status/expiry/owning user, then returns the user identity
     * and writes the granted scope into a request attribute; returns null on failure
     */
    public AuthTokenInfo authenticate(String rawToken, HttpServletRequest request) {
        DeployApiToken token = tokenRepository.selectOne(new LambdaQueryWrapper<DeployApiToken>()
                .eq(DeployApiToken::getTokenHash, sha256Hex(rawToken)));
        if (token == null || token.getStatus() == null || token.getStatus() != 1) {
            return null;
        }
        if (token.getExpiresAt() != null && token.getExpiresAt().isBefore(LocalDateTime.now())) {
            return null;
        }
        // The owning user must exist and be enabled (userId=0 is the built-in super-admin fallback,
        // allowed straight through)
        if (token.getUserId() != null && token.getUserId() != 0L) {
            DeployUser user = userRepository.selectById(token.getUserId());
            if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                return null;
            }
            // Same session-invalidation baseline as the JWT path: when a password change/logout writes
            // token_invalid_before, API tokens have neither Redis nor iat, so only the stored creation
            // time can be compared — otherwise "password change invalidates all tokens" would not apply
            // to API tokens (a stolen token stays usable within TTL); rows without a creation time are
            // not retroactively covered
            if (user.getTokenInvalidBefore() != null && token.getCreatedAt() != null
                    && token.getCreatedAt().isBefore(user.getTokenInvalidBefore())) {
                return null;
            }
        }
        AuthTokenInfo info = AuthTokenInfo.builder()
                .userId(token.getUserId())
                .account(token.getAccount())
                .clientType("api")
                .status(1)
                .build();
        request.setAttribute(SCOPE_ATTR, parseScope(token.getScope()));
        touch(token, request);
        return info;
    }

    /**
     * Whether the string looks like a plaintext API token
     */
    public static boolean isApiToken(String rawToken) {
        return rawToken != null && rawToken.startsWith(TOKEN_PREFIX);
    }

    /**
     * Scope normalization: trims spaces, dedups, requires codes to exist in the permission catalog and
     * to be held by the creator themselves
     * <p>
     * This endpoint needs only a login, so a creator can submit any code they hold; the scope must
     * therefore intersect the creator's effective permissions — checking "does the code exist" alone
     * would let any low-privilege user mint a user:edit / credential:view token and escalate. The wildcard
     * '*' is not in the catalog and means "creator must hold each point individually"; a super-admin
     * naturally matches all
     */
    private String normalizeScope(String scope, Long creatorUserId) {
        Set<String> parsed = parseScope(scope);
        if (parsed.isEmpty()) {
            return null;
        }
        Set<String> known = Permissions.catalog().stream()
                .map(Permissions.CatalogItem::code)
                .collect(Collectors.toSet());
        for (String code : parsed) {
            if (!known.contains(code)) {
                throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED, "Scope contains an unknown permission code: " + code);
            }
        }
        PermissionService.AuthInfo creator = permissionService.resolve(creatorUserId);
        List<String> exceeding = parsed.stream()
                .filter(code -> !creator.hasPermission(code))
                .toList();
        if (!exceeding.isEmpty()) {
            throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                    "Scope exceeds your own permissions and cannot be granted: " + String.join(",", exceeding));
        }
        return String.join(",", parsed);
    }

    /**
     * Parses the scope string into an ordered set
     */
    public static Set<String> parseScope(String scope) {
        Set<String> result = new LinkedHashSet<>();
        if (scope == null || scope.isBlank()) {
            return result;
        }
        for (String item : scope.split(",")) {
            String code = item.trim();
            if (!code.isEmpty()) {
                result.add(code);
            }
        }
        return result;
    }

    /**
     * Throttled update of last-used time/IP (no repeated writes within 60 seconds)
     */
    private void touch(DeployApiToken token, HttpServletRequest request) {
        long now = System.currentTimeMillis();
        Long prev = touchCache.get(token.getId());
        if (prev != null && now - prev < TOUCH_INTERVAL_MS) {
            return;
        }
        touchCache.put(token.getId(), now);
        try {
            DeployApiToken upd = new DeployApiToken();
            upd.setId(token.getId());
            upd.setLastUsedAt(LocalDateTime.now());
            upd.setLastUsedIp(clientIp(request));
            tokenRepository.updateById(upd);
        } catch (Exception e) {
            log.warn("Failed to update API token usage info id={}", token.getId(), e);
        }
    }

    private LocalDateTime expiresAt(Integer days) {
        if (days != null && days > MAX_EXPIRES_DAYS) {
            throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED,
                    "Expiry is capped at " + MAX_EXPIRES_DAYS + " days, got: " + days);
        }
        int effective = (days == null || days <= 0) ? DEFAULT_EXPIRES_DAYS : days;
        return LocalDateTime.now().plusDays(effective);
    }

    private static Long currentUserId() {
        Long userId = com.dockyard.server.common.auth.UserContext.getUserId();
        if (userId == null) {
            throw new IllegalStateException("Not authenticated");
        }
        return userId;
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * SHA-256 digest (lowercase hex)
     */
    public static String sha256Hex(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static TokenResp toResp(DeployApiToken token) {
        return TokenResp.builder()
                .id(token.getId())
                .name(token.getName())
                .tokenPrefix(token.getTokenPrefix())
                .scope(token.getScope())
                .status(token.getStatus())
                .expiresAt(token.getExpiresAt() == null ? null : token.getExpiresAt().format(FMT))
                .lastUsedAt(token.getLastUsedAt() == null ? null : token.getLastUsedAt().format(FMT))
                .lastUsedIp(token.getLastUsedIp())
                .createdAt(token.getCreatedAt() == null ? null : token.getCreatedAt().format(FMT))
                .build();
    }
}
