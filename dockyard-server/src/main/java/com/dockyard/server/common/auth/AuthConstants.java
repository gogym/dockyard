package com.dockyard.server.common.auth;

/**
 * Authentication-related constants shared by the token interceptor and services.
 */
public final class AuthConstants {

    private AuthConstants() {}

    /** Authorization header name */
    public static final String HEADER_AUTHORIZATION = "Authorization";

    /** Bearer token prefix */
    public static final String BEARER_PREFIX = "Bearer ";

    /** Length of the Bearer prefix */
    public static final int BEARER_PREFIX_LENGTH = BEARER_PREFIX.length();
}
