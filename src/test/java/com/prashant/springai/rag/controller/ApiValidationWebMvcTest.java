package com.prashant.springai.rag.controller;

import com.prashant.springai.rag.dto.AgentQueryRequest;
import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.dto.SourceCitation;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.GlobalExceptionHandler;
import com.prashant.springai.rag.exception.ResourceNotFoundException;
import com.prashant.springai.rag.service.ai.AgentOrchestratorService;
import com.prashant.springai.rag.service.ai.LLMOrderTrackingService;
import com.prashant.springai.rag.service.ai.RAGIngesterService;
import com.prashant.springai.rag.service.ai.RAGQueryService;
import com.prashant.springai.rag.service.extractor.DocumentContentExtractionService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AgentController.class, RAGController.class, LLMOrderTrackingController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class ApiValidationWebMvcTest {

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private AgentOrchestratorService agentOrchestratorService;

  @MockitoBean
  private RAGIngesterService ragIngesterService;

  @MockitoBean
  private RAGQueryService ragQueryService;

  @MockitoBean
  private DocumentContentExtractionService contentExtractionService;

  @MockitoBean
  private LLMOrderTrackingService orderTrackingService;

  @Test
  void agentQueryRejectsBlankOrOversizedQueryWith400() throws Exception {
    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"   \"}"))
      .andExpect(status().isBadRequest());

    String tooLong = "a".repeat(2001);
    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"" + tooLong + "\"}"))
      .andExpect(status().isBadRequest());
  }

  @Test
  void agentQuerySanitizesInputAndMapsOrderNotFoundTo404() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenReturn(new AgentQueryResponse(false, "COMBINED", null, "Order not found for order number ORD-9999."));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"  Where is ORD-9999?\\u0007  \"}"))
      .andExpect(status().isNotFound())
      .andExpect(jsonPath("$.success").value(false));

    ArgumentCaptor<AgentQueryRequest> captor = ArgumentCaptor.forClass(AgentQueryRequest.class);
    verify(agentOrchestratorService).process(captor.capture(), anyString());
    assertThat(captor.getValue().query()).isEqualTo("Where is ORD-9999?");
  }

  @Test
  void ragQueryValidatesAndSanitizesTypedDto() throws Exception {
    when(ragQueryService.askQuestionWithSources(anyString(), anyString(), anyList()))
      .thenReturn(new RagAnswerResult("30 days", List.of(new SourceCitation("policy.pdf", "doc-1", 0.91, 1))));

    mockMvc.perform(post("/rag/query")
        .param("fileName", "policy.pdf")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"question\":\"  Return window?\\u0000  \"}"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.success").value(true))
      .andExpect(jsonPath("$.answer").value("30 days"))
      .andExpect(jsonPath("$.fileName").value("policy.pdf"))
      .andExpect(jsonPath("$.sources[0].fileName").value("policy.pdf"));

    verify(ragQueryService).askQuestionWithSources("Return window?", "ollama", java.util.List.of("policy.pdf"));
  }

  @Test
  void ragUploadReturns422WhenNoExtractableText() throws Exception {
    when(contentExtractionService.extractPageContents(any()))
      .thenThrow(new BusinessValidationException("Document contains no extractable text."));

    MockMultipartFile file = new MockMultipartFile(
      "file",
      "empty.pdf",
      "application/pdf",
      "data".getBytes(StandardCharsets.UTF_8)
    );

    mockMvc.perform(multipart("/rag/upload").file(file).param("type", "POLICY"))
      .andExpect(status().isUnprocessableEntity())
      .andExpect(jsonPath("$.code").value("BUSINESS_VALIDATION_ERROR"));
  }

  @Test
  void ragUploadKeepsTypeErrorShape() throws Exception {
    MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes(StandardCharsets.UTF_8));

    mockMvc.perform(multipart("/rag/upload").file(file).param("type", "INVALID"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.success").value(false))
      .andExpect(jsonPath("$.allowedTypes").isArray());
  }

  @Test
  void orderTrackingSupportsBothGetAndPost() throws Exception {
    when(orderTrackingService.getOrderInformationFromLLM("ORD-0001", "status?", "ollama"))
      .thenReturn("Order ORD-0001 is SHIPPED.");

    mockMvc.perform(get("/order-tracking")
        .param("orderNumber", " ORD-0001 ")
        .param("userMessage", " status? "))
      .andExpect(status().isOk())
      .andExpect(content().string("Order ORD-0001 is SHIPPED."));

    mockMvc.perform(post("/order-tracking")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"orderNumber\":\" ORD-0001 \",\"userMessage\":\" status? \"}"))
      .andExpect(status().isOk())
      .andExpect(content().string("Order ORD-0001 is SHIPPED."));
  }

  @Test
  void ragDocumentsListAndDeleteEndpointsWork() throws Exception {
    UUID id = UUID.randomUUID();
    when(ragIngesterService.listDocuments()).thenReturn(List.of(
      new RagDocumentSummary(id, "policy.pdf", "POLICY", 4, Instant.parse("2026-12-16T00:00:00Z"))
    ));

    mockMvc.perform(get("/rag/documents"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].fileName").value("policy.pdf"))
      .andExpect(jsonPath("$[0].chunkCount").value(4));

    mockMvc.perform(delete("/rag/documents/{id}", id))
      .andExpect(status().isNoContent());

    UUID missingId = UUID.randomUUID();
    doThrow(new ResourceNotFoundException("Document not found: " + missingId))
      .when(ragIngesterService).deleteDocument(missingId);

    mockMvc.perform(delete("/rag/documents/{id}", missingId))
      .andExpect(status().isNotFound())
      .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
  }
}
