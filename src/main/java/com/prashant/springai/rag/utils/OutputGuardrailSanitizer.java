package com.prashant.springai.rag.utils;

import java.util.regex.Pattern;

/**
 * Redacts obvious secret and PII patterns from LLM responses before returning to callers.
 */
public final class OutputGuardrailSanitizer {

  private static final Pattern AWS_KEY_PATTERN = Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b");
  private static final Pattern API_KEY_PATTERN = Pattern.compile("\\bsk-[A-Za-z0-9_-]{20,}\\b");
  private static final Pattern SSN_PATTERN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");
  private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._-]{16,}\\b");

  private OutputGuardrailSanitizer() {
  }

  public static String redact(String output) {
    if (output == null || output.isEmpty()) {
      return output;
    }
    String sanitized = AWS_KEY_PATTERN.matcher(output).replaceAll("[REDACTED_AWS_KEY]");
    sanitized = API_KEY_PATTERN.matcher(sanitized).replaceAll("[REDACTED_API_KEY]");
    sanitized = SSN_PATTERN.matcher(sanitized).replaceAll("[REDACTED_SSN]");
    sanitized = BEARER_PATTERN.matcher(sanitized).replaceAll("Bearer [REDACTED_TOKEN]");
    return sanitized;
  }
}
