package com.prashant.springai.rag.config;

import com.prashant.springai.rag.utils.InputSanitizer;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;

import static org.assertj.core.api.Assertions.assertThat;

class CacheConfigAndSanitizerTest {

  @Test
  void cacheConfigRegistersAllFiveNamedCaches() {
    CacheConfig config = new CacheConfig();
    CacheManager manager = config.cacheManager(30, 5000, 60, 10000, 45, 5000, 120, 5000, 120, 5000);

    assertThat(manager.getCacheNames()).containsExactlyInAnyOrder(
      CacheConfig.INTENT_CLASSIFICATION_CACHE,
      CacheConfig.ORDER_READ_CACHE,
      CacheConfig.ORDER_LLM_RESPONSE_CACHE,
      CacheConfig.RAG_QUERY_RESPONSE_CACHE,
      CacheConfig.RAG_CONTEXT_CACHE
    );
  }

  @Test
  void inputSanitizerNormalizesLineEndingsAndStripsControlChars() {
    assertThat(InputSanitizer.sanitize(null)).isNull();
    assertThat(InputSanitizer.sanitize("  hello\r\nworld\u0007!  ")).isEqualTo("hello\nworld!");
  }
}
