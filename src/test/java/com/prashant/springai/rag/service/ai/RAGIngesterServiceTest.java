package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.ResourceNotFoundException;
import com.prashant.springai.rag.model.RagDocumentCatalog;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RAGIngesterServiceTest {

  @Test
  void deletesOldVersionEmbeddingsAfterAddingNewChunks() {
    VectorStore vectorStore = mock(VectorStore.class);
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    when(catalogRepo.findByFileName(any())).thenReturn(Optional.empty());

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);
    String trickyName = "o'reilly\\handbook.pdf";
    int chunks = service.loadAndIndexDocumentFromString("Sample policy content.", trickyName, RagDocumentType.POLICY);

    assertThat(chunks).isGreaterThan(0);
    ArgumentCaptor<List<Document>> addedCaptor = ArgumentCaptor.forClass(List.class);
    verify(vectorStore).add(addedCaptor.capture());
    assertThat(addedCaptor.getValue().get(0).getMetadata()).containsKey("documentId");
    assertThat(addedCaptor.getValue().get(0).getMetadata()).containsEntry("sourceSystem", "upload");

    ArgumentCaptor<Filter.Expression> filterCaptor = ArgumentCaptor.forClass(Filter.Expression.class);
    verify(vectorStore).delete(filterCaptor.capture());
    assertThat(filterCaptor.getValue().type()).isEqualTo(Filter.ExpressionType.AND);
  }

  @Test
  void reuploadingUnderDifferentTypeReusesDocumentIdAndUpdatesCatalogType() {
    VectorStore vectorStore = mock(VectorStore.class);
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    UUID existingId = UUID.randomUUID();
    RagDocumentCatalog existing = new RagDocumentCatalog();
    existing.setDocumentId(existingId);
    existing.setFileName("handbook.pdf");
    existing.setDocumentType(RagDocumentType.POLICY);
    existing.setIndexedAt(Instant.now());
    when(catalogRepo.findByFileName("handbook.pdf")).thenReturn(Optional.of(existing));

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);
    service.loadAndIndexDocumentFromString("Updated HR handbook content.", "handbook.pdf", RagDocumentType.EMPLOYEE);

    ArgumentCaptor<RagDocumentCatalog> savedCaptor = ArgumentCaptor.forClass(RagDocumentCatalog.class);
    verify(catalogRepo).save(savedCaptor.capture());
    assertThat(savedCaptor.getValue().getDocumentId()).isEqualTo(existingId);
    assertThat(savedCaptor.getValue().getDocumentType()).isEqualTo(RagDocumentType.EMPLOYEE);
    assertThat(savedCaptor.getValue().getSourceSystem()).isEqualTo("upload");
  }

  @Test
  void deleteDocumentRemovesVectorsByDocumentIdAndDeletesCatalogRow() {
    VectorStore vectorStore = mock(VectorStore.class);
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    UUID docId = UUID.randomUUID();
    RagDocumentCatalog existing = new RagDocumentCatalog();
    existing.setDocumentId(docId);
    existing.setFileName("policy.pdf");
    existing.setDocumentType(RagDocumentType.POLICY);
    when(catalogRepo.findById(docId)).thenReturn(Optional.of(existing));

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);
    service.deleteDocument(docId);

    ArgumentCaptor<Filter.Expression> filterCaptor = ArgumentCaptor.forClass(Filter.Expression.class);
    verify(vectorStore).delete(filterCaptor.capture());
    assertThat(((Filter.Value) filterCaptor.getValue().right()).value()).isEqualTo(docId.toString());
    verify(catalogRepo).delete(existing);
  }

  @Test
  void deleteMissingDocumentThrowsResourceNotFound() {
    VectorStore vectorStore = mock(VectorStore.class);
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    UUID docId = UUID.randomUUID();
    when(catalogRepo.findById(docId)).thenReturn(Optional.empty());

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);

    assertThatThrownBy(() -> service.deleteDocument(docId))
      .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void leavesOldChunksAndCatalogUntouchedWhenEmbeddingFails() {
    VectorStore vectorStore = mock(VectorStore.class);
    doThrow(new RuntimeException("Embedding service down")).when(vectorStore).add(anyList());
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);

    assertThatThrownBy(() -> service.loadAndIndexDocumentFromString("Valid policy text.", "policy.pdf", RagDocumentType.POLICY))
      .isInstanceOf(RuntimeException.class)
      .hasMessageContaining("Embedding service down");

    verify(vectorStore, never()).delete(any(Filter.Expression.class));
    verify(vectorStore, never()).delete(anyList());
    verify(catalogRepo, never()).save(any());
  }

  @Test
  void rejectsZeroChunksWithBusinessValidationException() {
    VectorStore vectorStore = mock(VectorStore.class);
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);

    assertThatThrownBy(() -> service.loadAndIndexDocumentFromString("   ", "empty.txt", RagDocumentType.POLICY))
      .isInstanceOf(BusinessValidationException.class)
      .hasMessageContaining("zero indexable chunks");

    verify(vectorStore, never()).add(anyList());
    verify(vectorStore, never()).delete(any(Filter.Expression.class));
  }
}
