package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.model.AgentIntent;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    assertThat(expr.type()).isEqualTo(Filter.ExpressionType.AND);
    assertThat(((Filter.Expression) expr.left()).type()).isEqualTo(Filter.ExpressionType.IN);
  }

  @Test
  void agentIntentFiltersByDocumentTypeMetadataAndReturnsSources() {
    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
      new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
        new com.prashant.springai.rag.security.ApiPrincipal("emp-1", java.util.Set.of("EMPLOYEE"), null),
        null,
        List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_EMPLOYEE"))
      )
    );
    try {
      MultiModelProviderService providerService = mock(MultiModelProviderService.class);
      when(providerService.executeLlmCall(anyString(), any()))
        .thenReturn(LlmCallResult.success("Employees get 15 days PTO."));

      VectorStore vectorStore = mock(VectorStore.class);
      Document doc = new Document("PTO policy text", Map.of(
        "fileName", "employee-handbook.txt",
        "documentId", "doc-123",
        "embeddingModel", "text-embedding-3-small"
      ));
      when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

      RAGQueryService service = createService(providerService, vectorStore);
      RagAnswerResult result = service.askQuestionWithAgentIntentWithSources("How many PTO days?", "ollama", AgentIntent.EMPLOYEE_HANDBOOK);

      assertThat(result.answer()).isEqualTo("Employees get 15 days PTO.");
      assertThat(result.sources()).hasSize(1);
      assertThat(result.sources().get(0).fileName()).isEqualTo("employee-handbook.txt");
      assertThat(result.sources().get(0).documentId()).isEqualTo("doc-123");

      ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
      verify(vectorStore).similaritySearch(captor.capture());
      Filter.Expression expr = captor.getValue().getFilterExpression();
      assertThat(expr.type()).isEqualTo(Filter.ExpressionType.EQ);
      assertThat(((Filter.Key) expr.left()).key()).isEqualTo("documentType");
      assertThat(((Filter.Value) expr.right()).value()).isEqualTo("EMPLOYEE");
    } finally {
      org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }
  }

  @Test
  void rejectsQueryWhenStoredChunkEmbeddingModelDiffers() {
    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    VectorStore vectorStore = mock(VectorStore.class);
    Document mismatchedDoc = new Document("Some text", Map.of(
      "fileName", "policy.pdf",
      "embeddingModel", "nomic-embed-text"
    ));
    when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(mismatchedDoc));

    RAGQueryService service = createService(providerService, vectorStore);

    assertThatThrownBy(() -> service.askQuestionWithSources("Policy?", "ollama", List.of("policy.pdf")))
      .isInstanceOf(BusinessValidationException.class)
      .hasMessageContaining("Embedding model mismatch");
  }

  @Test
  void cacheKeyPreservesFileNameCaseToMatchFilter() {
    RAGQueryService service = createService(mock(MultiModelProviderService.class), mock(VectorStore.class));
    String k1 = service.buildRagQueryCacheKey("hi", "ollama", List.of("Policy.pdf"));
    String k2 = service.buildRagQueryCacheKey("hi", "ollama", List.of("policy.pdf"));
    assertThat(k1).isNotEqualTo(k2);
  }
}
