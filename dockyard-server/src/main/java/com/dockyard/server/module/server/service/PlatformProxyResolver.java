package com.dockyard.server.module.server.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.net.Authenticator;
import java.nio.charset.StandardCharsets;
import java.security.Security;
import java.util.Base64;

/**
 * Resolves the platform-host outbound HTTP(S) proxy
 * ({@code t_deploy_server.git_proxy} of the {@code is_local=1} record) into a per-connection
 * route, so callers (in-process JGit repo browsing and webhook notifications) can apply it to
 * their own connection instead of relying on process-global JVM proxy properties.
 * <p>
 * Why not the old {@code System.setProperty("http.proxyHost", ...)} approach: those properties are
 * process-wide, so every outbound HTTP call the platform makes silently starts routing through the
 * proxy, which is exactly the fragile coupling we removed here. This resolver keeps the routing
 * decision per target URL, so a misconfigured proxy can no longer affect unrelated traffic.
 * <p>
 * Scope and limits (unchanged from before):
 * <ul>
 *   <li>Only the platform-host record drives in-process routing: a remote build machine's proxy
 *       belongs to another box and is applied separately as {@code git -c http.proxy=...}.</li>
 *   <li>Local and private addresses always bypass the proxy (loopback, RFC1918, link-local,
 *       {@code *.internal}/{@code *.svc}/{@code *.cluster.local} etc.), otherwise the platform
 *       cannot reach itself, its registries or internal webhooks.</li>
 *   <li>Unlike the previous behavior, an authenticated proxy ({@code http://user:pass@host}) is now
 *       supported: the address is still applied per connection, while the credentials are answered
 *       by a self-guarding {@link Authenticator} that only responds for this exact proxy host.</li>
 * </ul>
 */
@Slf4j
@Component
public class PlatformProxyResolver {

    /**
     * Direct-connect list: anything local or private bypasses the proxy. Matched as globs where
     * {@code *} stands for any sequence (so {@code 10.*} and {@code *.svc} both work).
     */
    private static final String[] NON_PROXY_HOSTS = {
            "localhost", "127.*", "10.*", "172.16.*", "172.17.*", "172.18.*", "172.19.*", "172.2*",
            "172.30.*", "172.31.*", "192.168.*", "169.254.*", "*.local", "*.internal", "*.intranet",
            "*.svc", "*.cluster.local", "*.pod"};

    private final DeployServerRepository deployServerRepository;

    /**
     * Currently effective proxy credentials, refreshed on every {@link #route(String)} so the
     * default {@link Authenticator} can answer a proxy 407 for HTTPS tunneling without a restart
     * when the platform-host proxy is edited. Volatile: read on the JDK's ConnectManager thread.
     */
    private volatile String proxyHost;
    private volatile int proxyPort;
    private volatile String proxyUser;
    private volatile String proxyPass;

    public PlatformProxyResolver(DeployServerRepository deployServerRepository) {
        this.deployServerRepository = deployServerRepository;
    }

    /**
     * One-time bootstrap for authenticated-proxy support over HTTPS. JDK 8u111+ disables Basic
     * proxy authentication during CONNECT tunneling by default, so an {@code https://} git remote
     * or webhook behind a password-protecting proxy fails with a 407 the JDK refuses to answer.
     * Clearing the disabled scheme and installing a scoped {@link Authenticator} re-enables it;
     * neither routes any traffic on its own (the proxy address is still applied per connection).
     */
    @PostConstruct
    public void init() {
        try {
            Security.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        } catch (Exception e) {
            log.warn("Failed to clear jdk.http.auth.tunneling.disabledSchemes; an authenticated "
                    + "proxy may not work for HTTPS targets", e);
        }
        Authenticator.setDefault(new PlatformProxyAuthenticator());
    }

    /**
     * Effective proxy target for one connection: the JDK {@link Proxy} plus optional pre-emptive
     * credentials. {@link #preemptiveAuth()} is only non-null when the proxy carries a username.
     */
    public record ProxyRoute(Proxy proxy, String user, String password) {

        public boolean hasAuth() {
            return user != null && !user.isBlank();
        }

        /** {@code Proxy-Authorization} header value (Basic), or null when the proxy is open. */
        public String preemptiveAuth() {
            if (!hasAuth()) {
                return null;
            }
            String token = Base64.getEncoder().encodeToString(
                    (user + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8));
            return "Basic " + token;
        }
    }

    /**
     * Resolves the proxy to use for a given target URL. Returns {@code null} for a direct
     * connection: no platform proxy configured, the value is malformed/non-http(s), the target is
     * loopback/private, or the URL cannot be parsed - all of which degrade safely to "no proxy".
     */
    public ProxyRoute route(String targetUrl) {
        ProxyEndpoint endpoint = parse(currentProxy());
        if (endpoint == null) {
            return null;
        }
        String targetHost = hostOf(targetUrl);
        if (targetHost == null || shouldBypass(targetHost)) {
            return null;
        }
        // Refresh credentials for the Authenticator (HTTPS CONNECT 407) before the caller connects
        this.proxyHost = endpoint.host();
        this.proxyPort = endpoint.port();
        this.proxyUser = endpoint.user();
        this.proxyPass = endpoint.pass();
        Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(endpoint.host(), endpoint.port()));
        return new ProxyRoute(proxy, endpoint.user(), endpoint.pass());
    }

    /** The platform-host record's raw {@code git_proxy} value (null when there is no such record). */
    private String currentProxy() {
        DeployServer local = deployServerRepository.selectOne(
                new LambdaQueryWrapper<DeployServer>().eq(DeployServer::getIsLocal, 1).last("limit 1"));
        return local == null ? null : local.getGitProxy();
    }

    /**
     * Parses {@code http://[user:pass@]host:port} into its parts; returns null for empty,
     * non-http(s) or malformed values so a bad entry degrades to a direct connection instead of
     * failing every HTTP call.
     */
    static ProxyEndpoint parse(String proxy) {
        if (proxy == null || proxy.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(proxy.trim());
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring the platform proxy, not a valid URL: {}", proxy);
            return null;
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            log.warn("Ignoring the platform proxy, only http(s) proxies are supported: {}", proxy);
            return null;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            log.warn("Ignoring the platform proxy, no host in: {}", proxy);
            return null;
        }
        int port = uri.getPort();
        if (port <= 0) {
            port = "https".equalsIgnoreCase(scheme) ? 443 : 80;
        }
        String user = uri.getUserInfo();
        String pass = null;
        if (user != null && !user.isBlank()) {
            int at = user.indexOf(':');
            if (at >= 0) {
                pass = user.substring(at + 1);
                user = user.substring(0, at);
            }
        }
        return new ProxyEndpoint(host, port, user == null || user.isBlank() ? null : user, pass);
    }

    /** Host portion of a target URL; null when it cannot be parsed (caller then goes direct). */
    private static String hostOf(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            try {
                return URI.create(url.trim()).getHost();
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    /** Whether a target host must bypass the proxy (loopback / private / internal cluster names). */
    static boolean shouldBypass(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String h = host.toLowerCase();
        for (String pattern : NON_PROXY_HOSTS) {
            if (matchesGlob(h, pattern.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    /** Glob match where {@code *} matches any sequence of characters. */
    private static boolean matchesGlob(String host, String pattern) {
        if (pattern.indexOf('*') < 0) {
            return host.equals(pattern);
        }
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '*') {
                regex.append(".*");
            } else {
                regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            }
        }
        return host.matches(regex.toString());
    }

    /** Effective proxy target (host + port + optional credentials). */
    record ProxyEndpoint(String host, int port, String user, String pass) {
    }

    /**
     * Answers proxy-auth challenges, but only for the currently configured platform proxy: any
     * other requestor (a plain server auth, or a proxy we do not own) gets {@code null} so this
     * process-global authenticator never leaks credentials anywhere else.
     */
    private final class PlatformProxyAuthenticator extends Authenticator {
        @Override
        protected PasswordAuthentication getPasswordAuthentication() {
            if (getRequestorType() != RequestorType.PROXY) {
                return null;
            }
            String user = proxyUser;
            if (user == null) {
                return null;
            }
            String requestingHost = getRequestingHost();
            int requestingPort = getRequestingPort();
            boolean match = requestingHost != null && requestingHost.equalsIgnoreCase(proxyHost)
                    && (requestingPort == proxyPort || proxyPort <= 0);
            if (!match) {
                return null;
            }
            return new PasswordAuthentication(user,
                    (proxyPass == null ? "" : proxyPass).toCharArray());
        }
    }
}
