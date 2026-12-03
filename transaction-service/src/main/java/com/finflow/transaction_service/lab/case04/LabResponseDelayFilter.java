package com.finflow.transaction_service.lab.case04;

import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabOnly;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * {@code api.response-delay-ms}: holds the response of a money-moving POST
 * for the configured time after the operation committed. The body is
 * buffered first, otherwise the JSON converter would already have flushed
 * it to the client.
 */
@LabOnly
@Component
public class LabResponseDelayFilter extends OncePerRequestFilter {

    static final Pattern DELAYED = Pattern.compile("^/(accounts/[^/]+/withdrawals|external-transfers)$");

    private final LabBreakpoints breakpoints;

    public LabResponseDelayFilter(LabBreakpoints breakpoints) {
        this.breakpoints = breakpoints;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !DELAYED.matcher(request.getRequestURI()).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int delay = breakpoints.intValue(Case04Lab.RESPONSE_DELAY);
        if (delay <= 0) {
            chain.doFilter(request, response);
            return;
        }
        ContentCachingResponseWrapper buffered = new ContentCachingResponseWrapper(response);
        chain.doFilter(request, buffered);
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        buffered.copyBodyToResponse();
    }
}
