package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.model.AgentClassificationResult;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.AgentRoute;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentClassificationServiceTest {

  @Test
  void doesNotCacheHeuristicFallbackResults() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    when(providerService.executeWithTimeoutOrThrow(anyString(), any()))
      .thenThrow(new RuntimeException("LLM unavailable"));

    ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(CacheConfig.INTENT_CLASSIFICATION_CACHE);
    AgentClassificationService service = new AgentClassificationService(
      providerService,
      new DefaultResourceLoader(),
      cacheManager
    );

    AgentClassificationResult result = service.classify("What is the return policy?", null, "ollama");
    assertThat(result.route()).isEqualTo(AgentRoute.RAG);
    assertThat(result.intent()).isEqualTo(AgentIntent.POLICY);

    Cache cache = cacheManager.getCache(CacheConfig.INTENT_CLASSIFICATION_CACHE);
    String key = service.buildClassificationCacheKey("What is the return policy?", null, "ollama");
    assertThat(cache.get(key)).isNull();
  }

  @Test
  void cachesCompleteLlmClassificationResults() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    AgentClassificationResult llmResult = new AgentClassificationResult(AgentRoute.TOOLS, AgentIntent.NONE);
    when(providerService.executeWithTimeoutOrThrow(anyString(), any())).thenReturn(llmResult);

    ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(CacheConfig.INTENT_CLASSIFICATION_CACHE);
    AgentClassificationService service = new AgentClassificationService(
      providerService,
      new DefaultResourceLoader(),
      cacheManager
    );

    AgentClassificationResult result = service.classify("Track my order", "ORD-0001", "ollama");
    assertThat(result).isEqualTo(llmResult);

    Cache cache = cacheManager.getCache(CacheConfig.INTENT_CLASSIFICATION_CACHE);
    String key = service.buildClassificationCacheKey("Track my order", "ORD-0001", "ollama");
    assertThat(cache.get(key, AgentClassificationResult.class)).isEqualTo(llmResult);
  }
}
