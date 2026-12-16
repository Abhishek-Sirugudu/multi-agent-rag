package com.prashant.springai.rag.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(ApiKeyProperties.class)
public class SecurityConfig {

  @Bean
  public SecurityFilterChain securityFilterChain(
    HttpSecurity http,
    ApiKeyProperties apiKeyProperties,
    ObjectMapper objectMapper
  ) throws Exception {
    ApiKeyAuthenticationFilter apiKeyFilter = new ApiKeyAuthenticationFilter(apiKeyProperties);
    RateLimitFilter rateLimitFilter = new RateLimitFilter(apiKeyProperties, objectMapper);

    http
      .csrf(AbstractHttpConfigurer::disable)
      .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
      .exceptionHandling(eh -> eh
        .authenticationEntryPoint((request, response, ex) ->
          writeProblem(response, request.getRequestURI(), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
            "Authentication required. Provide a valid API key.", objectMapper))
        .accessDeniedHandler((request, response, ex) ->
          writeProblem(response, request.getRequestURI(), HttpStatus.FORBIDDEN, "ACCESS_DENIED",
            "You do not have permission to access this resource.", objectMapper))
      )
      .authorizeHttpRequests(auth -> auth
        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
        .requestMatchers("/actuator/**").hasRole("ADMIN")
        .requestMatchers("/rag/upload").hasRole("ADMIN")
        .requestMatchers(HttpMethod.DELETE, "/rag/documents/**").hasRole("ADMIN")
        .requestMatchers("/orders/**").hasRole("ADMIN")
        .anyRequest().authenticated()
      )
      .addFilterBefore(apiKeyFilter, UsernamePasswordAuthenticationFilter.class)
      .addFilterAfter(rateLimitFilter, ApiKeyAuthenticationFilter.class);

    return http.build();
  }

  private void writeProblem(
    HttpServletResponse response,
    String path,
    HttpStatus status,
    String code,
    String detail,
    ObjectMapper objectMapper
  ) throws IOException {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(status.getReasonPhrase());
    problem.setInstance(URI.create(path));
    problem.setProperty("code", code);
    problem.setProperty("timestamp", Instant.now().toString());
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    objectMapper.writeValue(response.getWriter(), problem);
  }
}
