package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.dto.SourceCitation;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.LlmTimeoutException;
import com.prashant.springai.rag.exception.LlmUpstreamException;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import com.prashant.springai.rag.security.SecurityContextHelper;
import com.prashant.springai.rag.utils.LogSanitizer;
import com.prashant.springai.rag.utils.PromptReaderUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class RAGQueryService {
  private static final String RAG_QUERY_USER_PROMPT_PATH =
    "classpath:prompts/user-prompts/rag-query-user.txt";
  private static final String RAG_PROMPT_VERSION = "v1";
  private static final String RAG_CONTEXT_VERSION = "v1";
  private static final double NO_THRESHOLD = 0.0;

  private final MultiModelProviderService multiModelProviderService;
  private final VectorStore vectorStore;
  private final ResourceLoader resourceLoader;
  private final CacheManager cacheManager;
  private final RagDocumentCatalogRepository ragDocumentCatalogRepository;

  @Value("${app.rag.retrieval.default-top-k:3}")
  private int defaultTopK = 3;

  @Value("${app.rag.retrieval.combined-top-k:5}")
  private int combinedTopK = 5;

  @Value("${app.rag.retrieval.similarity-threshold:0.35}")
  private double similarityThreshold = 0.35;

  @Value("${spring.ai.openai.embedding.options.model:text-embedding-3-small}")
  private String embeddingModel = "text-embedding-3-small";

  @Value("${spring.ai.vectorstore.pgvector.dimensions:1536}")
  private int embeddingDimensions = 1536;

  public String askQuestion(String question, String aiProvider, Collection<String> fileNames) {
    return askQuestionWithSources(question, aiProvider, fileNames).answer();
  }

  public RagAnswerResult askQuestionWithSources(String question, String aiProvider, Collection<String> fileNames) {
    Set<String> callerRoles = SecurityContextHelper.currentRolesOrDefaultUser();
    List<String> resolvedFileNames = normalizeFileNames(fileNames);
    Filter.Expression filterExpression = combineWithRoleFilter(buildFileNameFilter(resolvedFileNames), callerRoles);
    String scopeKey = normalizeScope("FILE", resolvedFileNames, callerRoles);
    return executeRagQuery(question, aiProvider, filterExpression, scopeKey);
  }

  public String askQuestionWithAgentIntent(String question, String aiProvider, AgentIntent intent) {
    return askQuestionWithAgentIntentWithSources(question, aiProvider, intent).answer();
  }

  public RagAnswerResult askQuestionWithAgentIntentWithSources(String question, String aiProvider, AgentIntent intent) {
    Set<String> callerRoles = SecurityContextHelper.currentRolesOrDefaultUser();
    List<RagDocumentType> documentTypes = filterDocumentTypesByRoles(mapIntentToDocumentTypes(intent), callerRoles);
    if (documentTypes.isEmpty()) {
      return new RagAnswerResult("I don't have information about that in my knowledge base.", List.of());
    }
    Filter.Expression filterExpression = combineWithRoleFilter(buildDocumentTypeFilter(documentTypes), callerRoles);
    List<String> typeNames = documentTypes.stream().map(RagDocumentType::name).toList();
    String scopeKey = normalizeScope("TYPE", typeNames, callerRoles);
    return executeRagQuery(question, aiProvider, filterExpression, scopeKey);
  }

  public String fetchRelevantContext(String question, Collection<String> fileNames) {
    Set<String> callerRoles = SecurityContextHelper.currentRolesOrDefaultUser();
    List<String> resolvedFileNames = normalizeFileNames(fileNames);
    Filter.Expression filterExpression = combineWithRoleFilter(buildFileNameFilter(resolvedFileNames), callerRoles);
    String scopeKey = normalizeScope("FILE", resolvedFileNames, callerRoles);
    return executeContextRetrieval(question, filterExpression, scopeKey);
  }

  public String fetchRelevantContextWithAgentIntent(String question, AgentIntent intent) {
    Set<String> callerRoles = SecurityContextHelper.currentRolesOrDefaultUser();
    List<RagDocumentType> documentTypes = filterDocumentTypesByRoles(mapIntentToDocumentTypes(intent), callerRoles);
    if (documentTypes.isEmpty()) {
      return "";
    }
    Filter.Expression filterExpression = combineWithRoleFilter(buildDocumentTypeFilter(documentTypes), callerRoles);
    List<String> typeNames = documentTypes.stream().map(RagDocumentType::name).toList();
    String scopeKey = normalizeScope("TYPE", typeNames, callerRoles);
    return executeContextRetrieval(question, filterExpression, scopeKey);
  }

  private RagAnswerResult executeRagQuery(
    String question,
    String aiProvider,
    Filter.Expression filterExpression,
    String scopeKey
  ) {
    String cacheKey = buildRagQueryCacheKey(question, aiProvider, scopeKey);
    String loggedKey = LogSanitizer.hashKey(cacheKey);
    Cache cache = cacheManager.getCache(CacheConfig.RAG_QUERY_RESPONSE_CACHE);
    if (cache != null) {
      RagAnswerResult cached = cache.get(cacheKey, RagAnswerResult.class);
      if (cached != null) {
        log.info("[{}] HIT key={} -> returning cached response (LLM not invoked)",
          CacheConfig.RAG_QUERY_RESPONSE_CACHE, loggedKey);
        return cached;
      }
      log.info("[{}] MISS key={} -> running retrieval + LLM",
        CacheConfig.RAG_QUERY_RESPONSE_CACHE, loggedKey);
    }

    LlmAnswerWithSources outcome = generateRagAnswer(question, aiProvider, filterExpression);
    RagAnswerResult answerResult = outcome.answerResult();
    if (cache != null && outcome.cacheable()) {
      cache.put(cacheKey, answerResult);
      log.info("[{}] STORE key={}", CacheConfig.RAG_QUERY_RESPONSE_CACHE, loggedKey);
    } else if (cache != null) {
      log.info("[{}] SKIP-STORE key={} -> non-cacheable outcome", CacheConfig.RAG_QUERY_RESPONSE_CACHE, loggedKey);
    }
    return answerResult;
  }

  private String executeContextRetrieval(
    String question,
    Filter.Expression filterExpression,
    String scopeKey
  ) {
    if (!StringUtils.hasText(question)) {
      return "";
    }
    String cacheKey = buildRagContextCacheKey(question, scopeKey);
    String loggedKey = LogSanitizer.hashKey(cacheKey);
    Cache cache = cacheManager.getCache(CacheConfig.RAG_CONTEXT_CACHE);
    if (cache != null) {
      String cached = cache.get(cacheKey, String.class);
      if (cached != null) {
        log.info("[{}] HIT key={} -> returning cached context (retrieval not invoked)",
          CacheConfig.RAG_CONTEXT_CACHE, loggedKey);
        return cached;
      }
      log.info("[{}] MISS key={} -> running retrieval",
        CacheConfig.RAG_CONTEXT_CACHE, loggedKey);
    }

    String context = fetchRelevantContextInternal(question, filterExpression);
    if (cache != null && StringUtils.hasText(context)) {
      cache.put(cacheKey, context);
      log.info("[{}] STORE key={}", CacheConfig.RAG_CONTEXT_CACHE, loggedKey);
    } else if (cache != null) {
      log.info("[{}] SKIP-STORE key={} -> empty context", CacheConfig.RAG_CONTEXT_CACHE, loggedKey);
    }
    return context;
  }

  public String buildRagQueryCacheKey(String question, String aiProvider, Collection<String> fileNames) {
    return buildRagQueryCacheKey(
      question,
      aiProvider,
      normalizeScope("FILE", fileNames, SecurityContextHelper.currentRolesOrDefaultUser())
    );
  }

  public String buildRagContextCacheKey(String question, Collection<String> fileNames) {
    return buildRagContextCacheKey(
      question,
      normalizeScope("FILE", fileNames, SecurityContextHelper.currentRolesOrDefaultUser())
    );
  }

  private String buildRagQueryCacheKey(String question, String aiProvider, String scopeKey) {
    String normalizedProvider = normalizeProvider(aiProvider);
    String normalizedQuestion = normalizeQuestion(question);
    return String.join("|", normalizedProvider, scopeKey, RAG_PROMPT_VERSION, normalizedQuestion);
  }

  private String buildRagContextCacheKey(String question, String scopeKey) {
    String normalizedQuestion = normalizeQuestion(question);
    return String.join("|", scopeKey, RAG_CONTEXT_VERSION, normalizedQuestion);
  }

  private LlmAnswerWithSources generateRagAnswer(
    String question,
    String aiProvider,
    Filter.Expression filterExpression
  ) {
    log.info("RAG question ({})", LogSanitizer.summarize(question));

    if (!StringUtils.hasText(question)) {
      return new LlmAnswerWithSources(new RagAnswerResult("Please provide a question.", List.of()), false);
    }

    try {
      List<Document> relevantDocs = retrieveRelevantDocs(question, filterExpression, defaultTopK, similarityThreshold);

      if (relevantDocs.isEmpty()) {
        log.warn("No relevant documents found");
        return new LlmAnswerWithSources(
          new RagAnswerResult("I don't have information about that in my knowledge base.", List.of()),
          false
        );
      }

      validateEmbeddingMetadata(relevantDocs);
      log.info("Found {} relevant document(s)", relevantDocs.size());

      String context = relevantDocs.stream()
        .map(doc -> doc.getFormattedContent(MetadataMode.NONE))
        .collect(Collectors.joining("\n\n"));

      String userPromptTemplate = PromptReaderUtil.getPrompt(resourceLoader, RAG_QUERY_USER_PROMPT_PATH);
      String userPrompt = userPromptTemplate.formatted(question, context);

      LlmCallResult result = multiModelProviderService.executeLlmCall(
        "RAG query answer generation",
        () -> multiModelProviderService.getChatClient(aiProvider)
          .prompt()
          .user(userPrompt)
          .call()
          .content()
      );

      if (result.status() == LlmCallResult.Status.TIMEOUT) {
        throw new LlmTimeoutException(result.errorMessage(), null);
      }
      if (result.status() == LlmCallResult.Status.UPSTREAM_ERROR) {
        throw new LlmUpstreamException(result.errorMessage(), null);
      }
      if (result.status() == LlmCallResult.Status.EMPTY) {
        return new LlmAnswerWithSources(new RagAnswerResult("I'm unable to answer that question right now.", List.of()), false);
      }

      List<SourceCitation> sources = extractSources(relevantDocs);
      log.info("Answer generated successfully");
      return new LlmAnswerWithSources(new RagAnswerResult(result.content(), sources), true);

    } catch (NonTransientAiException | LlmTimeoutException | LlmUpstreamException | BusinessValidationException e) {
      throw e;
    } catch (Exception e) {
      log.error("Error during RAG query", e);
      throw new LlmUpstreamException("I'm unable to answer that question right now.", e);
    }
  }

  private String fetchRelevantContextInternal(String question, Filter.Expression filterExpression) {
    try {
      List<Document> relevantDocs = retrieveRelevantDocs(question, filterExpression, combinedTopK, similarityThreshold);
      if (relevantDocs.isEmpty()) {
        return "";
      }
      validateEmbeddingMetadata(relevantDocs);
      return relevantDocs.stream()
        .map(doc -> doc.getFormattedContent(MetadataMode.NONE))
        .collect(Collectors.joining("\n\n"));
    } catch (NonTransientAiException | BusinessValidationException ex) {
      throw ex;
    } catch (Exception ex) {
      log.error("Error retrieving RAG context for combined flow", ex);
      return "";
    }
  }

  private List<Document> retrieveRelevantDocs(
    String question,
    Filter.Expression filterExpression,
    int topK,
    double similarityThreshold
  ) {
    SearchRequest.Builder searchRequestBuilder = SearchRequest.builder()
      .query(question)
      .topK(topK);

    if (filterExpression != null) {
      log.info("Applying metadata filter for retrieval: {}", filterExpression);
      searchRequestBuilder.filterExpression(filterExpression);
    }

    if (similarityThreshold > NO_THRESHOLD) {
      searchRequestBuilder.similarityThreshold(similarityThreshold);
    }
    return vectorStore.similaritySearch(searchRequestBuilder.build());
  }

  private void validateEmbeddingMetadata(List<Document> docs) {
    for (Document doc : docs) {
      Map<String, Object> metadata = doc.getMetadata();
      if (metadata == null) {
        continue;
      }
      Object storedModel = metadata.get("embeddingModel");
      if (storedModel != null && StringUtils.hasText(storedModel.toString())
        && !storedModel.toString().equals(embeddingModel)) {
        throw new BusinessValidationException(
          "Embedding model mismatch: store holds chunks from '" + storedModel
            + "', configured model is '" + embeddingModel + "'. Re-index documents after switching embedding models."
        );
      }
      Object storedDims = metadata.get("embeddingDimensions");
      if (storedDims instanceof Number num && num.intValue() != embeddingDimensions) {
        throw new BusinessValidationException(
          "Embedding dimension mismatch: store holds " + num.intValue()
            + " dimensions, configured is " + embeddingDimensions + ". Re-index documents."
        );
      }
    }
  }

  private List<SourceCitation> extractSources(List<Document> docs) {
    Map<String, SourceCitation> uniqueSources = new LinkedHashMap<>();
    for (Document doc : docs) {
      Map<String, Object> metadata = doc.getMetadata();
      String fileName = metadata != null && metadata.get("fileName") != null
        ? metadata.get("fileName").toString()
        : null;
      String documentId = metadata != null && metadata.get("documentId") != null
        ? metadata.get("documentId").toString()
        : null;
      Integer pageNumber = metadata != null && metadata.get("pageNumber") instanceof Number num
        ? num.intValue()
        : null;
      Double score = doc.getScore();
      String dedupKey = Objects.toString(documentId, "") + "|" + Objects.toString(fileName, "") + "|" + Objects.toString(pageNumber, "");
      uniqueSources.putIfAbsent(dedupKey, new SourceCitation(fileName, documentId, score, pageNumber));
    }
    return List.copyOf(uniqueSources.values());
  }

  private Filter.Expression buildFileNameFilter(Collection<String> fileNames) {
    List<String> normalized = normalizeFileNames(fileNames);
    if (normalized.isEmpty()) {
      return null;
    }
    FilterExpressionBuilder builder = new FilterExpressionBuilder();
    if (normalized.size() == 1) {
      return builder.eq("fileName", normalized.get(0)).build();
    }
    return builder.in("fileName", normalized.toArray()).build();
  }

  private Filter.Expression buildDocumentTypeFilter(List<RagDocumentType> documentTypes) {
    if (documentTypes == null || documentTypes.isEmpty()) {
      return null;
    }
    FilterExpressionBuilder builder = new FilterExpressionBuilder();
    if (documentTypes.size() == 1) {
      return builder.eq("documentType", documentTypes.get(0).name()).build();
    }
    Object[] typeNames = documentTypes.stream().map(RagDocumentType::name).toArray();
    return builder.in("documentType", typeNames).build();
  }

  private List<RagDocumentType> mapIntentToDocumentTypes(AgentIntent intent) {
    if (intent == null) {
      return Collections.emptyList();
    }
    return switch (intent) {
      case EMPLOYEE_HANDBOOK -> List.of(RagDocumentType.EMPLOYEE);
      case POLICY_AND_EMPLOYEE -> List.of(RagDocumentType.POLICY, RagDocumentType.EMPLOYEE);
      case POLICY -> List.of(RagDocumentType.POLICY);
      case NONE -> Arrays.asList(RagDocumentType.values());
    };
  }

  private List<String> normalizeFileNames(Collection<String> fileNames) {
    if (fileNames == null || fileNames.isEmpty()) {
      return Collections.emptyList();
    }
    return fileNames.stream()
      .filter(StringUtils::hasText)
      .map(String::trim)
      .distinct()
      .sorted()
      .toList();
  }

  private String normalizeProvider(String aiProvider) {
    return Objects.requireNonNullElse(aiProvider, "").trim().toLowerCase(Locale.ROOT);
  }

  private String normalizeQuestion(String question) {
    if (!StringUtils.hasText(question)) {
      return "";
    }
    return question.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
  }

  private List<RagDocumentType> filterDocumentTypesByRoles(List<RagDocumentType> types, Set<String> callerRoles) {
    boolean canAccessEmployee = callerRoles.contains("ADMIN") || callerRoles.contains("EMPLOYEE");
    if (canAccessEmployee) {
      return types;
    }
    return types.stream()
      .filter(type -> type != RagDocumentType.EMPLOYEE)
      .toList();
  }

  private Filter.Expression combineWithRoleFilter(Filter.Expression baseFilter, Set<String> callerRoles) {
    if (callerRoles.contains("ADMIN") || callerRoles.contains("EMPLOYEE")) {
      return baseFilter;
    }
    FilterExpressionBuilder builder = new FilterExpressionBuilder();
    Filter.Expression roleFilter = builder.ne("documentType", RagDocumentType.EMPLOYEE.name()).build();
    if (baseFilter == null) {
      return roleFilter;
    }
    return builder.and(new FilterExpressionBuilder.Op(baseFilter), new FilterExpressionBuilder.Op(roleFilter)).build();
  }

  private String normalizeScope(String scopePrefix, Collection<String> values, Set<String> callerRoles) {
    String roleScope = callerRoles.stream().sorted().collect(Collectors.joining(","));
    if (values == null || values.isEmpty()) {
      return "ALL|ROLES:" + roleScope;
    }
    List<String> normalized = values.stream()
      .filter(StringUtils::hasText)
      .map(String::trim)
      .distinct()
      .sorted()
      .toList();
    if (normalized.isEmpty()) {
      return "ALL|ROLES:" + roleScope;
    }
    return scopePrefix + ":" + String.join(",", normalized) + "|ROLES:" + roleScope;
  }

  private record LlmAnswerWithSources(RagAnswerResult answerResult, boolean cacheable) {
  }
}
