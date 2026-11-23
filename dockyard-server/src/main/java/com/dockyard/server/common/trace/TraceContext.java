package com.dockyard.server.common.trace;

import org.slf4j.MDC;

/** Static access to the trace id bound to the current thread via MDC */
public final class TraceContext {

    private TraceContext() {
    }

    public static String getTraceId() {
        return MDC.get(TraceConstants.TRACE_ID);
    }

    public static void setTraceId(String traceId) {
        if (traceId != null && !traceId.isBlank()) {
            MDC.put(TraceConstants.TRACE_ID, traceId);
        }
    }

    public static void clear() {
        MDC.remove(TraceConstants.TRACE_ID);
    }
}
