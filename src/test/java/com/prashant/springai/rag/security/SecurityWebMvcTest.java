package com.prashant.springai.rag.security;

import com.prashant.springai.rag.controller.AgentController;
import com.prashant.springai.rag.controller.RAGController;
import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.exception.GlobalExceptionHandler;
import com.prashant.springai.rag.service.ai.AgentOrchestratorService;
import com.prashant.springai.rag.service.ai.RAGIngesterService;
import com.prashant.springai.rag.service.ai.RAGQueryService;
import com.prashant.springai.rag.service.extractor.DocumentContentExtractionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AgentController.class, RAGController.class})
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
@TestPropertySource(properties = {
  "app.security.header-name=X-API-Key",
  "app.security.rate-limit.requests-per-minute=2",
  "app.security.rate-limit.burst=2",
  "app.security.keys[0].name=user-1",
  "app.security.keys[0].sha256-hash=8c6976e5b5410415bde908bd4dee15dfb167a9c873fc4bb8a81f6f2ab448a918",
  "app.security.keys[0].roles[0]=USER",
  "app.security.keys[0].customer-id=CUST-001",
  "app.security.keys[1].name=admin-1",
  "app.security.keys[1].sha256-hash=240be518fabd2724ddb6f04eeb1da5967448d7e831c08c8fa822809f74c720a9",
  "app.security.keys[1].roles[0]=ADMIN"
})
class SecurityWebMvcTest {

  private static final String USER_KEY = "admin";
  private static final String ADMIN_KEY = "admin123";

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

  @Test
  void unauthenticatedRequestReturns401() throws Exception {
    mockMvc.perform(post("/agent/query")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"hello\"}"))
      .andExpect(status().isUnauthorized())
      .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  void userCannotAccessAdminEndpointsAndAdminCan() throws Exception {
    MockMultipartFile file = new MockMultipartFile("file", "doc.txt", "text/plain", "policy".getBytes(StandardCharsets.UTF_8));

    mockMvc.perform(multipart("/rag/upload").file(file).param("type", "POLICY")
        .header("X-API-Key", USER_KEY))
      .andExpect(status().isForbidden())
      .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

    mockMvc.perform(delete("/rag/documents/{id}", UUID.randomUUID())
        .header("X-API-Key", USER_KEY))
      .andExpect(status().isForbidden());

    when(contentExtractionService.extractPageContents(any())).thenReturn(List.of("policy text"));
    when(ragIngesterService.loadAndIndexPages(any(), anyString(), any())).thenReturn(1);

    mockMvc.perform(multipart("/rag/upload").file(file).param("type", "POLICY")
        .header("X-API-Key", ADMIN_KEY))
      .andExpect(status().isOk());

    mockMvc.perform(delete("/rag/documents/{id}", UUID.randomUUID())
        .header("X-API-Key", ADMIN_KEY))
      .andExpect(status().isNoContent());
  }

  @Test
  void rateLimitReturns429AfterBurstExhausted() throws Exception {
    when(agentOrchestratorService.process(any(), anyString()))
      .thenReturn(new AgentQueryResponse(true, "GENERAL", "ok", null));

    mockMvc.perform(post("/agent/query")
        .header("X-API-Key", ADMIN_KEY)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"one\"}"))
      .andExpect(status().isOk());

    mockMvc.perform(post("/agent/query")
        .header("X-API-Key", ADMIN_KEY)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"two\"}"))
      .andExpect(status().isOk());

    mockMvc.perform(post("/agent/query")
        .header("X-API-Key", ADMIN_KEY)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"query\":\"three\"}"))
      .andExpect(status().isTooManyRequests())
      .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
  }
}
