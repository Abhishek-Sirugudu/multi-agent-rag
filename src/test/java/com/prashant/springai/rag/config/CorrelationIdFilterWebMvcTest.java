package com.prashant.springai.rag.config;

import com.prashant.springai.rag.controller.AgentController;
import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.exception.GlobalExceptionHandler;
import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.security.SecurityConfig;
import com.prashant.springai.rag.service.ai.AgentOrchestratorService;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AgentController.class)
@Import({GlobalExceptionHandler.class, CorrelationIdFilter.class, SecurityConfig.class})
@WithMockUser(roles = "USER")
class CorrelationIdFilterWebMvcTest {

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private AgentOrchestratorService agentOrchestratorService;

  @Test
  void generatesCorrelationIdWhenHeaderMissingAndClearsMdc() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenReturn(new AgentQueryResponse(true, "GENERAL", "ok", null));

    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"hello\"}"))
      .andExpect(status().isOk())
      .andExpect(header().exists(CorrelationIdFilter.CORRELATION_ID_HEADER));

    assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY)).isNull();
  }

  @Test
  void echoesCorrelationIdInHeaderAndIncludesItInProblemDetail() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenThrow(new InvalidInputException("Bad provider"));

    mockMvc.perform(post("/agent/query")
        .header(CorrelationIdFilter.CORRELATION_ID_HEADER, "corr-abc-123")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"hello\"}"))
      .andExpect(status().isBadRequest())
      .andExpect(header().string(CorrelationIdFilter.CORRELATION_ID_HEADER, "corr-abc-123"))
      .andExpect(jsonPath("$.correlationId").value("corr-abc-123"));

    assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY)).isNull();
  }
}
