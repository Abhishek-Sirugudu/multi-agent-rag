package com.prashant.springai.rag.utils;

import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Formats user text and cache keys for logging without exposing raw questions or PII.
 */
public final class LogSanitizer {

  private static final int SUMMARY_HASH_CHARS = 8;
  private static final int KEY_HASH_CHARS = 12;

  private LogSanitizer() {
  }

  public static String summarize(String text) {
    if (!StringUtils.hasText(text)) {
      return "len=0,hash=none";
    }
    return "len=" + text.length() + ",hash=" + shortSha256(text, SUMMARY_HASH_CHARS);
  }

  public static String hashKey(String cacheKey) {
    if (!StringUtils.hasText(cacheKey)) {
      return "sha256:empty";
    }
    return "sha256:" + shortSha256(cacheKey, KEY_HASH_CHARS);
  }

  private static String shortSha256(String input, int hexChars) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash).substring(0, hexChars);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }
}
