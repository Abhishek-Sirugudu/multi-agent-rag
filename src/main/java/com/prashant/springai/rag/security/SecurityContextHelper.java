package com.prashant.springai.rag.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.stream.Collectors;

public final class SecurityContextHelper {

  private SecurityContextHelper() {
  }

  public static ApiPrincipal currentPrincipal() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated()) {
      return null;
    }
    if (auth.getPrincipal() instanceof ApiPrincipal apiPrincipal) {
      return apiPrincipal;
    }
    Set<String> roles = auth.getAuthorities().stream()
      .map(GrantedAuthority::getAuthority)
      .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
      .collect(Collectors.toUnmodifiableSet());
    return new ApiPrincipal(auth.getName(), roles, null);
  }

  public static Set<String> currentRolesOrDefaultUser() {
    ApiPrincipal principal = currentPrincipal();
    if (principal == null || principal.roles() == null || principal.roles().isEmpty()) {
      return Set.of("USER");
    }
    return principal.roles();
  }
}
