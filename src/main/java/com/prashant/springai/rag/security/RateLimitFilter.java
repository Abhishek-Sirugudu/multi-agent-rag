package com.prashant.springai.rag.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

  private static final Set<String> RATE_LIMITED_PATHS = Set.of(
    "/agent/query",
    "/rag/query",
    "/order-tracking"
  );

  private final ApiKeyProperties apiKeyProperties;
  private final ObjectMapper objectMapper;
  private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !RATE_LIMITED_PATHS.contains(request.getRequestURI());
  }

  @Override
  protected void doFilterInternal(
    HttpServletRequest request,
    HttpServletResponse response,
    FilterChain filterChain
  ) throws ServletException, IOException {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated()) {
      filterChain.doFilter(request, response);
      return;
    }

    String bucketKey = auth.getName();
    Bucket bucket = buckets.computeIfAbsent(bucketKey, k -> createBucket());
    if (bucket.tryConsume(1)) {
      filterChain.doFilter(request, response);
      return;
    }

    ProblemDetail problem = ProblemDetail.forStatusAndDetail(
      HttpStatus.TOO_MANY_REQUESTS,
      "Rate limit exceeded. Please retry later."
    );
    problem.setTitle(HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase());
    problem.setInstance(URI.create(request.getRequestURI()));
    problem.setProperty("code", "RATE_LIMIT_EXCEEDED");
    problem.setProperty("timestamp", Instant.now().toString());

    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    objectMapper.writeValue(response.getWriter(), problem);
  }

  private Bucket createBucket() {
    int rpm = Math.max(1, apiKeyProperties.getRateLimit().getRequestsPerMinute());
    int burst = Math.max(1, apiKeyProperties.getRateLimit().getBurst());
    Bandwidth limit = Bandwidth.builder()
      .capacity(burst)
      .refillGreedy(rpm, Duration.ofMinutes(1))
      .build();
    return Bucket.builder().addLimit(limit).build();
  }
}
