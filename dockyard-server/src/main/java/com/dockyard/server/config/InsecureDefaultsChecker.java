package com.dockyard.server.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Startup self-check against weak default secrets:
 * <ul>
 *   <li>asserts the effective {@code dockyard.jwt.secret} is at least 32 chars and not one
 *       of the default values that ever appeared in the repo history;</li>
 *   <li>asserts {@code dockyard.jenkins.login-password} is not one of the leaked default
 *       passwords (e.g. {@code jenkins@2026});</li>
 *   <li>asserts {@code dockyard.jenkins.login-username} / {@code login-password} are actually
 *       injected (non-blank), so removing the defaults from {@link JenkinsProperties} cannot
 *       silently pass as null.</li>
 * </ul>
 * <p>
 * If any known default is in effect, anyone could forge a JWT with {@code clientType=jenkins}
 * and {@code userId=0} to gain super-admin; therefore startup must be blocked here. For a
 * one-off local run, set {@code dockyard.jenkins.insecure-defaults-allowed=true} to downgrade
 * the failure to a warn - never enable that flag on the prod profile.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InsecureDefaultsChecker implements InitializingBean {

    /**
     * JWT default secrets that ever appeared in the repo history; a profile hitting any of
     * them counts as a weak default.
     */
    private static final Set<String> KNOWN_JWT_SECRETS = Set.of(
            "DevSecretKeyForDevelopmentEnvironmentOnly123456",
            "YourSecretKeyMustBeAtLeast32CharactersLong",
            "dev-only-insecure-default-secret-32bytes"
    );

    /**
     * Known leaked default passwords. These exact values were used as the
     * fallback admin password in early deployments of the predecessor project
     * and are publicly disclosed; any deployment still using one must rotate
     * immediately. Kept here so the startup self-check can detect and block them.
     */
    private static final Set<String> KNOWN_PASSWORDS = Set.of("jenkins@2026", "dockyard-local");

    /**
     * Anything shorter is rejected outright (consistent with JwtUtil, the HS256 minimum).
     */
    private static final int MIN_JWT_SECRET_LENGTH = 32;

    private final Environment environment;
    private final JenkinsProperties jenkinsProperties;

    @Override
    public void afterPropertiesSet() {
        Set<String> problems = new LinkedHashSet<>();

        String jwtSecret = environment.getProperty("dockyard.jwt.secret");
        if (jwtSecret == null || jwtSecret.isBlank()) {
            problems.add("dockyard.jwt.secret is not injected: provide a >= 32 character key via JWT_SECRET");
        } else if (jenkinsProperties.isInsecureDefaultsAllowed()) {
            // Explicit override mode still logs a warning once, so the flag cannot be left on unnoticed
            if (isKnownJwtSecret(jwtSecret)) {
                log.warn("dockyard.jenkins.insecure-defaults-allowed=true: a known default JWT secret was allowed; "
                        + "never bring this into production");
            }
        } else {
            if (isKnownJwtSecret(jwtSecret)) {
                problems.add("dockyard.jwt.secret matches a known default key from the repo history; anyone could forge a "
                        + "super-admin token with clientType=jenkins / userId=0 from it. Inject a dedicated >= 32 char secret "
                        + "(for a one-off local run use -Ddockyard.jenkins.insecure-defaults-allowed=true)");
            }
            if (jwtSecret.length() < MIN_JWT_SECRET_LENGTH) {
                problems.add("dockyard.jwt.secret is shorter than " + MIN_JWT_SECRET_LENGTH
                        + " chars (current length: " + jwtSecret.length() + ")");
            }
        }

        String loginPassword = jenkinsProperties.getLoginPassword();
        String loginUsername = jenkinsProperties.getLoginUsername();
        // Require non-blank account/password regardless of the override flag, so AuthService
        // never walks into a null branch
        if (loginUsername == null || loginUsername.isBlank()) {
            problems.add("dockyard.jenkins.login-username is not injected: provide the fallback admin account via DOCKYARD_JENKINS_LOGIN_USERNAME");
        }
        if (loginPassword == null || loginPassword.isBlank()) {
            problems.add("dockyard.jenkins.login-password is not injected: provide the fallback admin password via DOCKYARD_JENKINS_LOGIN_PASSWORD");
        }
        if (jenkinsProperties.isInsecureDefaultsAllowed()) {
            if (KNOWN_PASSWORDS.contains(loginPassword)) {
                log.warn("dockyard.jenkins.insecure-defaults-allowed=true: a leaked default admin password was allowed; "
                        + "never bring this into production");
            }
        } else if (KNOWN_PASSWORDS.contains(loginPassword)) {
            problems.add("dockyard.jenkins.login-password is still a leaked default password; "
                    + "inject a dedicated one via DOCKYARD_JENKINS_LOGIN_PASSWORD (for a one-off local run use "
                    + "-Ddockyard.jenkins.insecure-defaults-allowed=true)");
        }

        if (problems.isEmpty()) {
            log.info("Insecure defaults self-check passed (insecureDefaultsAllowed={})",
                    jenkinsProperties.isInsecureDefaultsAllowed());
            return;
        }
        String detail = String.join(System.lineSeparator(), problems);
        throw new IllegalStateException("Insecure defaults self-check failed (" + problems.size() + " problem(s)); "
                + "inject dedicated secrets for the environment variables above. For a one-off local run only, "
                + "temporarily set dockyard.jenkins.insecure-defaults-allowed=true: "
                + System.lineSeparator() + detail);
    }

    private boolean isKnownJwtSecret(String secret) {
        String trimmed = secret.trim();
        for (String known : KNOWN_JWT_SECRETS) {
            if (known.equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        // Fallback: common placeholders / weak secrets are rejected too (case-insensitive)
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return lower.equals("secret") || lower.equals("changeme") || lower.equals("jwtsecret");
    }
}
