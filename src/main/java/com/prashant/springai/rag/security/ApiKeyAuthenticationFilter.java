package com.prashant.springai.rag.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@RequiredArgsConstructor
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

  private final ApiKeyProperties apiKeyProperties;

  @Override
  protected void doFilterInternal(
    HttpServletRequest request,
    HttpServletResponse response,
    FilterChain filterChain
  ) throws ServletException, IOException {
    String rawKey = request.getHeader(apiKeyProperties.getHeaderName());
    if (StringUtils.hasText(rawKey) && SecurityContextHolder.getContext().getAuthentication() == null) {
      String incomingHash = sha256Hex(rawKey.trim());
      ApiKeyProperties.ApiKeyEntry matched = findMatchingEntry(incomingHash);
      if (matched != null) {
        Set<String> roles = matched.getRoles().stream()
          .filter(StringUtils::hasText)
          .map(r -> r.trim().toUpperCase(Locale.ROOT))
          .collect(Collectors.toUnmodifiableSet());

        List<SimpleGrantedAuthority> authorities = roles.stream()
          .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
          .toList();

        ApiPrincipal principal = new ApiPrincipal(matched.getName(), roles, matched.getCustomerId());
        UsernamePasswordAuthenticationToken auth =
          new UsernamePasswordAuthenticationToken(principal, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(auth);
      }
    }

    filterChain.doFilter(request, response);
  }

  private ApiKeyProperties.ApiKeyEntry findMatchingEntry(String incomingHash) {
    if (apiKeyProperties.getKeys() == null) {
      return null;
    }
    byte[] incomingBytes = incomingHash.getBytes(StandardCharsets.UTF_8);
    for (ApiKeyProperties.ApiKeyEntry entry : apiKeyProperties.getKeys()) {
      if (!StringUtils.hasText(entry.getSha256Hash())) {
        continue;
      }
      byte[] configuredBytes = entry.getSha256Hash().trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
      if (MessageDigest.isEqual(incomingBytes, configuredBytes)) {
        return entry;
      }
    }
    return null;
  }

  public static String sha256Hex(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }
}
