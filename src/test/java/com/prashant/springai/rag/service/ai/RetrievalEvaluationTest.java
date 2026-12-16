package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.RagDocumentCatalog;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import com.prashant.springai.rag.security.ApiPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RetrievalEvaluationTest {

  private static final List<String> VOCAB = List.of(
    "order", "track", "tracking", "sms", "whatsapp", "packed", "shipped", "return", "refund", "courier",
    "employee", "handbook", "work", "hours", "pto", "sick", "leave", "vpn", "mfa", "remote"
  );

  private RAGIngesterService ingesterService;
  private RAGQueryService queryService;

  @BeforeEach
  void setUp() throws Exception {
    EmbeddingModel stubEmbeddingModel = new EmbeddingModel() {
      @Override
      public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> inputs = request.getInstructions();
        for (int i = 0; i < inputs.size(); i++) {
          embeddings.add(new Embedding(embedText(inputs.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
      }

      @Override
      public float[] embed(Document document) {
        return embedText(document.getText());
      }
    };

    SimpleVectorStore delegate = SimpleVectorStore.builder(stubEmbeddingModel).build();
    VectorStore vectorStore = new VectorStore() {
      private final List<Document> trackedDocs = new ArrayList<>();

      @Override
      public void add(List<Document> documents) {
        trackedDocs.addAll(documents);
        delegate.add(documents);
      }

      @Override
      public void delete(List<String> idList) {
        trackedDocs.removeIf(d -> idList.contains(d.getId()));
        delegate.delete(idList);
      }

      @Override
      public void delete(Filter.Expression filterExpression) {
        List<String> toDelete = trackedDocs.stream()
          .filter(d -> matchesFilter(d, filterExpression))
          .map(Document::getId)
          .toList();
        if (!toDelete.isEmpty()) {
          delete(toDelete);
        }
      }

      @Override
      public List<Document> similaritySearch(SearchRequest request) {
        return delegate.similaritySearch(request);
      }
    };
    Map<UUID, RagDocumentCatalog> catalogStore = new LinkedHashMap<>();
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    when(catalogRepo.save(any(RagDocumentCatalog.class))).thenAnswer(inv -> {
      RagDocumentCatalog doc = inv.getArgument(0);
      if (doc.getDocumentId() == null) {
        doc.setDocumentId(UUID.randomUUID());
      }
      catalogStore.put(doc.getDocumentId(), doc);
      return doc;
    });
    when(catalogRepo.findByFileName(anyString())).thenAnswer(inv -> {
      String name = inv.getArgument(0);
      return catalogStore.values().stream().filter(d -> d.getFileName().equals(name)).findFirst();
    });
    when(catalogRepo.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(catalogStore.get(inv.getArgument(0))));
    when(catalogRepo.findAll()).thenAnswer(inv -> new ArrayList<>(catalogStore.values()));
    when(catalogRepo.findAll(any(Sort.class))).thenAnswer(inv -> new ArrayList<>(catalogStore.values()));
    org.mockito.Mockito.doAnswer(inv -> {
      RagDocumentCatalog doc = inv.getArgument(0);
      catalogStore.remove(doc.getDocumentId());
      return null;
    }).when(catalogRepo).delete(any(RagDocumentCatalog.class));

    MultiModelProviderService providerService = mock(MultiModelProviderService.class);
    when(providerService.executeLlmCall(anyString(), any()))
      .thenReturn(LlmCallResult.success("Synthesized answer from retrieved context."));

    ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(
      CacheConfig.RAG_QUERY_RESPONSE_CACHE,
      CacheConfig.RAG_CONTEXT_CACHE
    );

    ingesterService = new RAGIngesterService(vectorStore, catalogRepo);
    queryService = new RAGQueryService(providerService, vectorStore, new DefaultResourceLoader(), cacheManager, catalogRepo);
    ReflectionTestUtils.setField(queryService, "similarityThreshold", 0.10);

    String policyText = new ClassPathResource("docs/ecommerce-policy-special-customer.txt")
      .getContentAsString(StandardCharsets.UTF_8);
    String handbookText = new ClassPathResource("docs/employee-handbook.txt")
      .getContentAsString(StandardCharsets.UTF_8);

    ingesterService.loadAndIndexDocumentFromString(policyText, "ecommerce-policy-special-customer.txt", RagDocumentType.POLICY);
    ingesterService.loadAndIndexDocumentFromString(handbookText, "employee-handbook.txt", RagDocumentType.EMPLOYEE);

    ApiPrincipal employee = new ApiPrincipal("emp-1", java.util.Set.of("EMPLOYEE"), null);
    SecurityContextHolder.getContext().setAuthentication(
      new UsernamePasswordAuthenticationToken(employee, null, List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE")))
    );
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void userRoleCannotRetrieveEmployeeHandbookDocuments() {
    ApiPrincipal user = new ApiPrincipal("user-1", java.util.Set.of("USER"), "CUST-001");
    SecurityContextHolder.getContext().setAuthentication(
      new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority("ROLE_USER")))
    );

    RagAnswerResult result = queryService.askQuestionWithAgentIntentWithSources(
      "Are VPN and MFA mandatory for remote work?", "ollama", AgentIntent.EMPLOYEE_HANDBOOK);

    assertThat(result.answer()).isEqualTo("I don't have information about that in my knowledge base.");
    assertThat(result.sources()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "'How do I track my order via SMS or WhatsApp?', POLICY, ecommerce-policy-special-customer.txt",
    "'What is the return and refund policy?', POLICY, ecommerce-policy-special-customer.txt",
    "'How long does PACKED status take before shipping?', POLICY, ecommerce-policy-special-customer.txt",
    "'What are the standard business work hours?', EMPLOYEE_HANDBOOK, employee-handbook.txt",
    "'Are VPN and MFA mandatory for remote work?', EMPLOYEE_HANDBOOK, employee-handbook.txt",
    "'How is PTO and sick leave accrued?', EMPLOYEE_HANDBOOK, employee-handbook.txt"
  })
  void evaluationSetRetrievesExpectedSourceDocument(String question, AgentIntent intent, String expectedFile) {
    RagAnswerResult result = queryService.askQuestionWithAgentIntentWithSources(question, "ollama", intent);

    assertThat(result.answer()).isEqualTo("Synthesized answer from retrieved context.");
    assertThat(result.sources()).isNotEmpty();
    assertThat(result.sources().stream().map(s -> s.fileName())).contains(expectedFile);
  }

  @Test
  void fullDocumentLifecycleUploadListQueryReuploadDelete() {
    List<RagDocumentSummary> initialDocs = ingesterService.listDocuments();
    assertThat(initialDocs).hasSize(2);

    RagDocumentSummary handbook = initialDocs.stream()
      .filter(d -> d.fileName().equals("employee-handbook.txt"))
      .findFirst()
      .orElseThrow();

    // Re-upload under a different type reuses the same documentId
    ingesterService.loadAndIndexDocumentFromString("Updated VPN and MFA remote work policy.", "employee-handbook.txt", RagDocumentType.GENERAL);
    List<RagDocumentSummary> afterReupload = ingesterService.listDocuments();
    assertThat(afterReupload).hasSize(2);
    RagDocumentSummary updated = afterReupload.stream()
      .filter(d -> d.fileName().equals("employee-handbook.txt"))
      .findFirst()
      .orElseThrow();
    assertThat(updated.id()).isEqualTo(handbook.id());
    assertThat(updated.type()).isEqualTo("GENERAL");

    // Delete removes catalog row and vector chunks
    ingesterService.deleteDocument(updated.id());
    assertThat(ingesterService.listDocuments()).hasSize(1);

    RagAnswerResult afterDelete = queryService.askQuestionWithSources(
      "Are VPN and MFA mandatory?", "ollama", List.of("employee-handbook.txt"));
    assertThat(afterDelete.answer()).isEqualTo("I don't have information about that in my knowledge base.");
    assertThat(afterDelete.sources()).isEmpty();
  }

  private static float[] embedText(String text) {
    String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT);
    float[] vec = new float[VOCAB.size()];
    double normSq = 0.0;
    for (int i = 0; i < VOCAB.size(); i++) {
      if (normalized.contains(VOCAB.get(i))) {
        vec[i] = 1.0f;
        normSq += 1.0;
      }
    }
    if (normSq == 0.0) {
      vec[0] = 0.01f;
      return vec;
    }
    double norm = Math.sqrt(normSq);
    for (int i = 0; i < vec.length; i++) {
      vec[i] = (float) (vec[i] / norm);
    }
    return vec;
  }

  private static boolean matchesFilter(Document doc, Filter.Expression expr) {
    if (expr == null) {
      return true;
    }
    if (expr.type() == Filter.ExpressionType.AND) {
      return matchesFilter(doc, (Filter.Expression) expr.left())
        && matchesFilter(doc, (Filter.Expression) expr.right());
    }
    if (expr.type() == Filter.ExpressionType.EQ) {
      String key = ((Filter.Key) expr.left()).key();
      Object expected = ((Filter.Value) expr.right()).value();
      return expected.equals(doc.getMetadata().get(key));
    }
    if (expr.type() == Filter.ExpressionType.NE) {
      String key = ((Filter.Key) expr.left()).key();
      Object expected = ((Filter.Value) expr.right()).value();
      return !expected.equals(doc.getMetadata().get(key));
    }
    if (expr.type() == Filter.ExpressionType.IN) {
      String key = ((Filter.Key) expr.left()).key();
      Object rawExpected = ((Filter.Value) expr.right()).value();
      List<?> expectedList = rawExpected instanceof List<?> list ? list : List.of(rawExpected);
      Object actual = doc.getMetadata().get(key);
      if (actual instanceof java.util.Collection<?> actualCollection) {
        return actualCollection.stream().anyMatch(expectedList::contains);
      }
      return expectedList.contains(actual);
    }
    return false;
  }
}
