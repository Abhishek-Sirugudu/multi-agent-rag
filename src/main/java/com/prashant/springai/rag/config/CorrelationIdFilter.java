package com.prashant.springai.rag.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Propagates or generates a correlation ID for every HTTP request, binds it to MDC,
 * and echoes it in the X-Correlation-Id response header.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
  public static final String CORRELATION_ID_MDC_KEY = "correlationId";
  private static final int MAX_CORRELATION_ID_LENGTH = 64;

  @Override
  protected void doFilterInternal(
    HttpServletRequest request,
    HttpServletResponse response,
    FilterChain filterChain
  ) throws ServletException, IOException {
    String correlationId = resolveCorrelationId(request.getHeader(CORRELATION_ID_HEADER));
    MDC.put(CORRELATION_ID_MDC_KEY, correlationId);
    response.setHeader(CORRELATION_ID_HEADER, correlationId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(CORRELATION_ID_MDC_KEY);
    }
  }

  private String resolveCorrelationId(String headerValue) {
    if (!StringUtils.hasText(headerValue)) {
      return UUID.randomUUID().toString();
    }
    String sanitized = headerValue.trim().replaceAll("[\\r\\n]", "");
    if (sanitized.length() > MAX_CORRELATION_ID_LENGTH) {
      return sanitized.substring(0, MAX_CORRELATION_ID_LENGTH);
    }
    return StringUtils.hasText(sanitized) ? sanitized : UUID.randomUUID().toString();
  }
}
