package com.prashant.springai.rag.security;

import java.security.Principal;
import java.util.Set;

public record ApiPrincipal(
  String name,
  Set<String> roles,
  String customerId
) implements Principal {

  @Override
  public String getName() {
    return name;
  }

  public boolean hasRole(String role) {
    return roles != null && roles.contains(role);
  }

  public boolean isAdmin() {
    return hasRole("ADMIN");
  }

  public boolean isEmployee() {
    return hasRole("EMPLOYEE");
  }
}
