package com.prashant.springai.rag.exception;

import com.prashant.springai.rag.controller.AgentController;
import com.prashant.springai.rag.controller.LLMOrderTrackingController;
import com.prashant.springai.rag.controller.RAGController;
import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.service.ai.AgentOrchestratorService;
import com.prashant.springai.rag.service.ai.LLMOrderTrackingService;
import com.prashant.springai.rag.service.ai.RAGIngesterService;
import com.prashant.springai.rag.service.ai.RAGQueryService;
import com.prashant.springai.rag.service.extractor.DocumentContentExtractionService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.concurrent.CompletionException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AgentController.class, RAGController.class, LLMOrderTrackingController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class GlobalExceptionHandlerWebMvcTest {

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
  void malformedJsonReturns400ProblemDetail() throws Exception {
    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{invalid-json"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.status").value(400));
  }

  @Test
  void missingRequiredParamReturns400ProblemDetail() throws Exception {
    mockMvc.perform(get("/order-tracking").param("orderNumber", "ORD-0001"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.status").value(400));
  }

  @Test
  void unknownPathReturns404ProblemDetail() throws Exception {
    mockMvc.perform(get("/does-not-exist"))
      .andExpect(status().isNotFound())
      .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void oversizeUploadReturns413ProblemDetail() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenThrow(new MaxUploadSizeExceededException(1024));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"hello\"}"))
      .andExpect(status().isPayloadTooLarge())
      .andExpect(jsonPath("$.status").value(413))
      .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
  }

  @Test
  void guardrailBlockedWrappedInCompletionExceptionReturns403() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenThrow(new CompletionException(new NonTransientAiException("403 content blocked: SSN pattern detected")));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"my ssn is 123-45-6789\"}"))
      .andExpect(status().isForbidden())
      .andExpect(jsonPath("$.status").value(403))
      .andExpect(jsonPath("$.code").value("GUARDRAIL_BLOCKED"));
  }

  @Test
  void upstreamFailureReturns502() throws Exception {
    when(orderTrackingService.getOrderInformationFromLLM(anyString(), anyString(), anyString()))
      .thenThrow(new LlmUpstreamException("AI provider failed", null));

    mockMvc.perform(get("/order-tracking")
        .param("orderNumber", "ORD-0001")
        .param("userMessage", "status"))
      .andExpect(status().isBadGateway())
      .andExpect(jsonPath("$.status").value(502))
      .andExpect(jsonPath("$.code").value("AI_UPSTREAM_ERROR"));
  }

  @Test
  void llmTimeoutReturns504() throws Exception {
    when(orderTrackingService.getOrderInformationFromLLM(anyString(), anyString(), anyString()))
      .thenThrow(new LlmTimeoutException("LLM request timed out", null));

    mockMvc.perform(get("/order-tracking")
        .param("orderNumber", "ORD-0001")
        .param("userMessage", "status"))
      .andExpect(status().isGatewayTimeout())
      .andExpect(jsonPath("$.status").value(504))
      .andExpect(jsonPath("$.code").value("LLM_TIMEOUT"));
  }

  @Test
  void invalidInputReturns400() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenThrow(new InvalidInputException("Unknown provider"));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"hello\"}"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
  }

  @Test
  void resourceNotFoundReturns404() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenThrow(new ResourceNotFoundException("Order ORD-9999 not found"));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"where is ORD-9999?\"}"))
      .andExpect(status().isNotFound())
      .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
  }

  @Test
  void existingHappyPathUnchanged() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenReturn(new AgentQueryResponse(true, "GENERAL", "Hello!", null));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"hi\"}"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.success").value(true))
      .andExpect(jsonPath("$.answer").value("Hello!"));
  }
}
