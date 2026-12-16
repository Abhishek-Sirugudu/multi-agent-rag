package com.prashant.springai.rag.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@Data
@ConfigurationProperties(prefix = "app.security")
public class ApiKeyProperties {

  private String headerName = "X-API-Key";
  private List<ApiKeyEntry> keys = new ArrayList<>();
  private RateLimit rateLimit = new RateLimit();

  @Data
  public static class ApiKeyEntry {
    private String name;
    private String sha256Hash;
    private List<String> roles = new ArrayList<>();
    private String customerId;
  }

  @Data
  public static class RateLimit {
    private int requestsPerMinute = 60;
    private int burst = 20;
  }
}
