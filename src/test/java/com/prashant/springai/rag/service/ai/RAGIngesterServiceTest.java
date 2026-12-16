package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.Optional;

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
    when(catalogRepo.findByFileNameAndDocumentType(any(), any())).thenReturn(Optional.empty());

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);
    String trickyName = "o'reilly\\handbook.pdf";
    int chunks = service.loadAndIndexDocumentFromString("Sample policy content.", trickyName, RagDocumentType.POLICY);

    assertThat(chunks).isGreaterThan(0);
    verify(vectorStore).add(anyList());
    ArgumentCaptor<Filter.Expression> filterCaptor = ArgumentCaptor.forClass(Filter.Expression.class);
    verify(vectorStore).delete(filterCaptor.capture());
    assertThat(filterCaptor.getValue().type()).isEqualTo(Filter.ExpressionType.AND);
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
