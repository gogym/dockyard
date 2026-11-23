package com.dockyard.server.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Binds a trace id to every request: accepts an inbound {@code X-Trace-Id} /
 * {@code X-Request-ID} header (gateway-generated), otherwise generates one;
 * echoes it back via {@code X-Trace-Id} so the trace id in 500 responses can be
 * grepped directly in the logs ({@code [%X{traceId}]} in the log4j2 pattern).
 */
public class TraceIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId = request.getHeader(TraceConstants.HEADER_TRACE_ID);
        if (traceId == null || traceId.isBlank()) {
            traceId = request.getHeader(TraceConstants.HEADER_REQUEST_ID);
        }
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        TraceContext.setTraceId(traceId);
        response.setHeader(TraceConstants.HEADER_TRACE_ID, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }
}
