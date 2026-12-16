package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.exception.ResourceNotFoundException;
import com.prashant.springai.rag.model.RagDocumentCatalog;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class RAGIngesterService {

  private final VectorStore vectorStore;
  private final RagDocumentCatalogRepository ragDocumentCatalogRepository;

  @Value("${app.rag.chunk.size:500}")
  private int chunkSize = 500;

  @Value("${app.rag.chunk.min-size-chars:350}")
  private int minChunkSizeChars = 350;

  @Value("${app.rag.chunk.min-length-to-embed:5}")
  private int minChunkLengthToEmbed = 5;

  @Value("${app.rag.chunk.max-num-chunks:10000}")
  private int maxNumChunks = 10000;

  @Value("${app.rag.chunk.keep-separator:true}")
  private boolean keepSeparator = true;

  @Value("${spring.ai.openai.embedding.options.model:text-embedding-3-small}")
  private String embeddingModel = "text-embedding-3-small";

  @Value("${spring.ai.vectorstore.pgvector.dimensions:1536}")
  private int embeddingDimensions = 1536;

  @Transactional
  @CacheEvict(
    cacheNames = {CacheConfig.RAG_QUERY_RESPONSE_CACHE, CacheConfig.RAG_CONTEXT_CACHE},
    allEntries = true
  )
  public int loadAndIndexDocumentFromString(String content, String filename, RagDocumentType documentType) {
    return loadAndIndexPages(List.of(content == null ? "" : content), filename, documentType, false);
  }

  @Transactional
  @CacheEvict(
    cacheNames = {CacheConfig.RAG_QUERY_RESPONSE_CACHE, CacheConfig.RAG_CONTEXT_CACHE},
    allEntries = true
  )
  public int loadAndIndexPages(List<String> pages, String filename, RagDocumentType documentType) {
    return loadAndIndexPages(pages, filename, documentType, pages != null && pages.size() > 1);
  }

  private int loadAndIndexPages(
    List<String> pages,
    String filename,
    RagDocumentType documentType,
    boolean includePageNumbers
  ) {
    log.info("Indexing document: {}", filename);
    String normalizedFileName = normalizeFileName(filename);
    RagDocumentType normalizedDocumentType = Objects.requireNonNull(documentType, "Document type is required.");
    validateEmbeddingModelConsistency(normalizedFileName);

    String documentVersion = UUID.randomUUID().toString();
    RagDocumentCatalog existingCatalog = ragDocumentCatalogRepository.findByFileName(normalizedFileName).orElse(null);
    UUID documentId = existingCatalog != null && existingCatalog.getDocumentId() != null
      ? existingCatalog.getDocumentId()
      : UUID.randomUUID();

    List<Document> sourceDocuments = new ArrayList<>();
    if (pages != null) {
      for (int i = 0; i < pages.size(); i++) {
        String pageText = pages.get(i);
        if (!StringUtils.hasText(pageText)) {
          continue;
        }
        Integer pageNumber = includePageNumbers ? (i + 1) : null;
        sourceDocuments.add(new Document(
          pageText,
          buildMetadata(documentId, normalizedFileName, "upload", normalizedDocumentType, documentVersion, pageNumber)
        ));
      }
    }

    List<Document> chunks = sourceDocuments.isEmpty() ? List.of() : createSplitter().apply(sourceDocuments);
    if (chunks.isEmpty()) {
      throw new BusinessValidationException("Document produced zero indexable chunks.");
    }

    log.info("Split '{}' into {} chunks (documentId={}, version={})", normalizedFileName, chunks.size(), documentId, documentVersion);
    vectorStore.add(chunks);

    deleteOldVersionEmbeddings(documentId, documentVersion);
    upsertDocumentCatalog(existingCatalog, documentId, normalizedFileName, normalizedDocumentType, chunks.size());
    log.info("Indexed {} chunks from '{}' (documentId={}, version={})", chunks.size(), normalizedFileName, documentId, documentVersion);
    return chunks.size();
  }

  @Transactional(readOnly = true)
  public List<RagDocumentSummary> listDocuments() {
    return ragDocumentCatalogRepository.findAll(Sort.by(Sort.Direction.DESC, "indexedAt")).stream()
      .map(doc -> new RagDocumentSummary(
        doc.getDocumentId(),
        doc.getFileName(),
        doc.getDocumentType().name(),
        doc.getChunkCount(),
        doc.getIndexedAt()
      ))
      .toList();
  }

  @Transactional
  @CacheEvict(
    cacheNames = {CacheConfig.RAG_QUERY_RESPONSE_CACHE, CacheConfig.RAG_CONTEXT_CACHE},
    allEntries = true
  )
  public void deleteDocument(UUID documentId) {
    RagDocumentCatalog catalog = ragDocumentCatalogRepository.findById(documentId)
      .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + documentId));

    Filter.Expression filterExpression = new FilterExpressionBuilder()
      .eq("documentId", documentId.toString())
      .build();
    vectorStore.delete(filterExpression);
    ragDocumentCatalogRepository.delete(catalog);
    log.info("Deleted document '{}' (documentId={})", catalog.getFileName(), documentId);
  }

  private void validateEmbeddingModelConsistency(String currentFileName) {
    List<RagDocumentCatalog> existingDocs = ragDocumentCatalogRepository.findAll();
    for (RagDocumentCatalog doc : existingDocs) {
      if (doc.getFileName().equals(currentFileName)) {
        continue;
      }
      if (StringUtils.hasText(doc.getEmbeddingModel()) && !doc.getEmbeddingModel().equals(embeddingModel)) {
        throw new BusinessValidationException(
          "Embedding model mismatch: store contains documents indexed with '" + doc.getEmbeddingModel()
            + "', configured model is '" + embeddingModel + "'. Re-index existing documents after switching embedding models."
        );
      }
      if (doc.getEmbeddingDimensions() != null && doc.getEmbeddingDimensions() != embeddingDimensions) {
        throw new BusinessValidationException(
          "Embedding dimension mismatch: store contains documents with " + doc.getEmbeddingDimensions()
            + " dimensions, configured is " + embeddingDimensions + ". Re-index existing documents."
        );
      }
    }
  }

  private String normalizeFileName(String fileName) {
    if (!StringUtils.hasText(fileName)) {
      throw new InvalidInputException("File name is required for indexing.");
    }
    return fileName.trim();
  }

  private void deleteOldVersionEmbeddings(UUID documentId, String currentVersion) {
    FilterExpressionBuilder b = new FilterExpressionBuilder();
    Filter.Expression filterExpression = b.and(
      b.eq("documentId", documentId.toString()),
      b.ne("documentVersion", currentVersion)
    ).build();
    log.info("Removing old-version embeddings for documentId={} (keeping version={})", documentId, currentVersion);
    vectorStore.delete(filterExpression);
  }

  private void upsertDocumentCatalog(
    RagDocumentCatalog existingCatalog,
    UUID documentId,
    String fileName,
    RagDocumentType documentType,
    int chunkCount
  ) {
    RagDocumentCatalog catalogRecord = existingCatalog != null ? existingCatalog : new RagDocumentCatalog();
    catalogRecord.setDocumentId(documentId);
    catalogRecord.setFileName(fileName);
    catalogRecord.setDocumentType(documentType);
    catalogRecord.setSourceSystem("upload");
    catalogRecord.setChunkCount(chunkCount);
    catalogRecord.setEmbeddingModel(embeddingModel);
    catalogRecord.setEmbeddingDimensions(embeddingDimensions);
    catalogRecord.setIndexedAt(Instant.now());
    ragDocumentCatalogRepository.save(catalogRecord);
  }

  private Map<String, Object> buildMetadata(
    UUID documentId,
    String fileName,
    String sourceSystem,
    RagDocumentType documentType,
    String documentVersion,
    Integer pageNumber
  ) {
    Map<String, Object> metadata = new HashMap<>();
    metadata.put("documentId", documentId.toString());
    metadata.put("fileName", fileName);
    metadata.put("documentType", documentType.name());
    metadata.put("allowedRoles", resolveAllowedRoles(documentType));
    metadata.put("sourceSystem", sourceSystem);
    metadata.put("documentVersion", documentVersion);
    metadata.put("embeddingModel", embeddingModel);
    metadata.put("embeddingDimensions", embeddingDimensions);
    metadata.put("indexedAt", Instant.now().toString());
    if (pageNumber != null) {
      metadata.put("pageNumber", pageNumber);
    }
    return metadata;
  }

  private List<String> resolveAllowedRoles(RagDocumentType documentType) {
    if (documentType == RagDocumentType.EMPLOYEE) {
      return List.of("EMPLOYEE", "ADMIN");
    }
    return List.of("USER", "EMPLOYEE", "ADMIN");
  }

  private TokenTextSplitter createSplitter() {
    return new TokenTextSplitter(
      chunkSize,
      minChunkSizeChars,
      minChunkLengthToEmbed,
      maxNumChunks,
      keepSeparator
    );
  }
}
