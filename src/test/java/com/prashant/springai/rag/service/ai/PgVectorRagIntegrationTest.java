package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.model.RagDocumentType;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class PgVectorRagIntegrationTest {

  @Container
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg16")
    .withDatabaseName("ai_ecommerce")
    .withUsername("postgres")
    .withPassword("postgres");

  @DynamicPropertySource
  static void registerProps(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.ai.openai.api-key", () -> "test-key");
  }

  @TestConfiguration
  static class StubAiConfig {
    @Bean
    @Primary
    EmbeddingModel stubEmbeddingModel() {
      return new EmbeddingModel() {
        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
          List<Embedding> list = new ArrayList<>();
          for (int i = 0; i < request.getInstructions().size(); i++) {
            float[] vec = new float[1536];
            vec[0] = 1.0f;
            list.add(new Embedding(vec, i));
          }
          return new EmbeddingResponse(list);
        }

        @Override
        public float[] embed(Document document) {
          float[] vec = new float[1536];
          vec[0] = 1.0f;
          return vec;
        }
      };
    }

    @Bean
    @Primary
    ChatModel stubChatModel() {
      return org.mockito.Mockito.mock(ChatModel.class);
    }
  }

  @Autowired
  private RAGIngesterService ingesterService;

  @Autowired
  private RAGQueryService queryService;

  @MockitoBean
  private MultiModelProviderService multiModelProviderService;

  @Test
  void endToEndUploadListQueryReuploadDeleteAgainstPgVector() {
    when(multiModelProviderService.executeLlmCall(anyString(), any()))
      .thenReturn(LlmCallResult.success("30-day return window."));

    int chunks = ingesterService.loadAndIndexDocumentFromString(
      "Customers can return items within 30 days.", "pg-policy.txt", RagDocumentType.POLICY);
    assertThat(chunks).isGreaterThan(0);

    List<RagDocumentSummary> docs = ingesterService.listDocuments();
    assertThat(docs).extracting(RagDocumentSummary::fileName).contains("pg-policy.txt");

    RagAnswerResult result = queryService.askQuestionWithSources("Return window?", "ollama", List.of("pg-policy.txt"));
    assertThat(result.answer()).isEqualTo("30-day return window.");
    assertThat(result.sources()).isNotEmpty();

    RagDocumentSummary doc = docs.stream().filter(d -> d.fileName().equals("pg-policy.txt")).findFirst().orElseThrow();
    ingesterService.deleteDocument(doc.id());

    RagAnswerResult afterDelete = queryService.askQuestionWithSources("Return window?", "ollama", List.of("pg-policy.txt"));
    assertThat(afterDelete.answer()).isEqualTo("I don't have information about that in my knowledge base.");
  }
}
