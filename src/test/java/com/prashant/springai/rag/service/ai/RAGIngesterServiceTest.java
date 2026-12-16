package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.repository.RagDocumentCatalogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RAGIngesterServiceTest {

  @Test
  void deletesExistingVectorsUsingFilterExpressionForQuotesAndBackslashes() {
    VectorStore vectorStore = mock(VectorStore.class);
    RagDocumentCatalogRepository catalogRepo = mock(RagDocumentCatalogRepository.class);
    when(catalogRepo.findByFileNameAndDocumentType(any(), any())).thenReturn(Optional.empty());

    RAGIngesterService service = new RAGIngesterService(vectorStore, catalogRepo);
    String trickyName = "o'reilly\\handbook.pdf";
    int chunks = service.loadAndIndexDocumentFromString("Sample policy content.", trickyName, RagDocumentType.POLICY);

    assertThat(chunks).isGreaterThan(0);
    ArgumentCaptor<Filter.Expression> filterCaptor = ArgumentCaptor.forClass(Filter.Expression.class);
    verify(vectorStore).delete(filterCaptor.capture());
    Filter.Expression expr = filterCaptor.getValue();
    assertThat(expr.type()).isEqualTo(Filter.ExpressionType.EQ);
    assertThat(((Filter.Value) expr.right()).value()).isEqualTo(trickyName);
  }
}
