package com.dockyard.server.common.trace;

/** Trace propagation constants: MDC key and accepted inbound headers */
public final class TraceConstants {

    public static final String TRACE_ID = "traceId";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String HEADER_REQUEST_ID = "X-Request-ID";

    private TraceConstants() {
    }
}
