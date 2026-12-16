package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.exception.ResourceNotFoundException;
import com.prashant.springai.rag.model.RagDocumentCatalog;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
@AllArgsConstructor
public class RAGIngesterService {

  private static final int CHUNK_SIZE = 500;
  private static final int MIN_CHUNK_SIZE_CHARS = 350;
  private static final int MIN_CHUNK_LENGTH_TO_EMBED = 5;
  private static final int MAX_NUM_CHUNKS = 10000;
  private static final boolean KEEP_SEPARATOR = true;

  private final VectorStore vectorStore;
  private final RagDocumentCatalogRepository ragDocumentCatalogRepository;

  @Transactional
  @CacheEvict(
    cacheNames = {CacheConfig.RAG_QUERY_RESPONSE_CACHE, CacheConfig.RAG_CONTEXT_CACHE},
    allEntries = true
  )
  public int loadAndIndexDocumentFromString(String content, String filename, RagDocumentType documentType) {
    log.info("Indexing document: {}", filename);
    String normalizedFileName = normalizeFileName(filename);
    RagDocumentType normalizedDocumentType = Objects.requireNonNull(documentType, "Document type is required.");
    String documentVersion = UUID.randomUUID().toString();

    RagDocumentCatalog existingCatalog = ragDocumentCatalogRepository.findByFileName(normalizedFileName).orElse(null);
    UUID documentId = existingCatalog != null && existingCatalog.getDocumentId() != null
      ? existingCatalog.getDocumentId()
      : UUID.randomUUID();

    Document document = new Document(
      content == null ? "" : content,
      buildMetadata(documentId, normalizedFileName, "upload", normalizedDocumentType, documentVersion)
    );
    List<Document> chunks = createSplitter().apply(List.of(document));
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
    catalogRecord.setIndexedAt(Instant.now());
    ragDocumentCatalogRepository.save(catalogRecord);
  }

  private Map<String, Object> buildMetadata(
    UUID documentId,
    String fileName,
    String sourceSystem,
    RagDocumentType documentType,
    String documentVersion
  ) {
    Map<String, Object> metadata = new HashMap<>();
    metadata.put("documentId", documentId.toString());
    metadata.put("fileName", fileName);
    metadata.put("documentType", documentType.name());
    metadata.put("sourceSystem", sourceSystem);
    metadata.put("documentVersion", documentVersion);
    metadata.put("indexedAt", Instant.now().toString());
    return metadata;
  }

  private TokenTextSplitter createSplitter() {
    return new TokenTextSplitter(
      CHUNK_SIZE,
      MIN_CHUNK_SIZE_CHARS,
      MIN_CHUNK_LENGTH_TO_EMBED,
      MAX_NUM_CHUNKS,
      KEEP_SEPARATOR
    );
  }
}
