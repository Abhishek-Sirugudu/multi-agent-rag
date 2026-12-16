package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RAGQueryServiceTest {

  private RAGQueryService createService(MultiModelProviderService providerService, VectorStore vectorStore) {
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    when(catalogRepo.findAll()).thenReturn(Collections.emptyList());

    ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(
      CacheConfig.RAG_QUERY_RESPONSE_CACHE,
      CacheConfig.RAG_CONTEXT_CACHE
    );
    RAGQueryService service = new RAGQueryService(
      providerService,
      vectorStore,
      new DefaultResourceLoader(),
      cacheManager,
      catalogRepo
    );
    ReflectionTestUtils.setField(service, "defaultTopK", 3);
    ReflectionTestUtils.setField(service, "combinedTopK", 5);
    ReflectionTestUtils.setField(service, "similarityThreshold", 0.60);
    return service;
  }

  @Test
  void askQuestionDoesNotRetryWithoutThresholdWhenNoDocsMatch() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    VectorStore vectorStore = mock(VectorStore.class);
    when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(Collections.emptyList());

    RAGQueryService service = createService(providerService, vectorStore);
    String answer = service.askQuestion("What is the secret policy?", "ollama", List.of("policy.pdf"));

    assertThat(answer).isEqualTo("I don't have information about that in my knowledge base.");
    verify(vectorStore, times(1)).similaritySearch(any(SearchRequest.class));
    verifyNoInteractions(providerService);
  }

  @Test
  void fetchRelevantContextDoesNotRetryWithoutThresholdWhenNoDocsMatch() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    VectorStore vectorStore = mock(VectorStore.class);
    when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(Collections.emptyList());

    RAGQueryService service = createService(providerService, vectorStore);
    String context = service.fetchRelevantContext("Unmatched question", List.of("policy.pdf"));

    assertThat(context).isEmpty();
    verify(vectorStore, times(1)).similaritySearch(any(SearchRequest.class));
  }

  @Test
  void askQuestionAppliesConfiguredThresholdAndReturnsLlmAnswerWhenDocsMatch() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    when(providerService.executeLlmCall(anyString(), any()))
      .thenReturn(LlmCallResult.success("Returns are accepted within 30 days."));

    VectorStore vectorStore = mock(VectorStore.class);
    when(vectorStore.similaritySearch(any(SearchRequest.class)))
      .thenReturn(List.of(new Document("Return policy allows 30-day returns.")));

    RAGQueryService service = createService(providerService, vectorStore);
    String answer = service.askQuestion("What is the return window?", "ollama", List.of("policy.pdf"));

    assertThat(answer).isEqualTo("Returns are accepted within 30 days.");
    ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
    verify(vectorStore, times(1)).similaritySearch(captor.capture());
    assertThat(captor.getValue().getSimilarityThreshold()).isEqualTo(0.60);
  }

  @Test
  void buildsFilterExpressionSafelyForQuotesAndBackslashes() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    VectorStore vectorStore = mock(VectorStore.class);
    when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(Collections.emptyList());

    RAGQueryService service = createService(providerService, vectorStore);
    String trickyName = "o'reilly\\handbook.pdf";
    service.askQuestion("Any leave?", "ollama", List.of(trickyName, "a'b\\c.txt"));

    ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
    verify(vectorStore, times(1)).similaritySearch(captor.capture());
    Filter.Expression expr = captor.getValue().getFilterExpression();
    assertThat(expr).isNotNull();
    assertThat(expr.type()).isEqualTo(Filter.ExpressionType.IN);
  }
}
