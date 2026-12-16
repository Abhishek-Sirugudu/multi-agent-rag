package com.prashant.springai.rag.controller;

import com.prashant.springai.rag.dto.AgentQueryRequest;
import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.service.ai.AgentOrchestratorService;
import com.prashant.springai.rag.utils.AIProviderConstants;
import com.prashant.springai.rag.utils.InputSanitizer;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@RestController
@RequestMapping("/agent")
@AllArgsConstructor
public class AgentController {

  private final AgentOrchestratorService agentOrchestratorService;

  @PostMapping("/query")
  public ResponseEntity<AgentQueryResponse> query(
    @RequestHeader(
      value = AIProviderConstants.AI_PROVIDER_HEADER,
      required = false,
      defaultValue = AIProviderConstants.OLLAMA
    ) String aiProvider,
    @Valid @RequestBody AgentQueryRequest request
  ) {
    String sanitizedQuery = InputSanitizer.sanitize(request.query());
    if (!StringUtils.hasText(sanitizedQuery)) {
      return ResponseEntity.badRequest()
        .body(new AgentQueryResponse(false, null, null, "query is required"));
    }

    AgentQueryResponse response = agentOrchestratorService.process(new AgentQueryRequest(sanitizedQuery), aiProvider);
    if (!response.success()) {
      HttpStatus errorStatus = isNotFoundError(response.error()) ? HttpStatus.NOT_FOUND : HttpStatus.BAD_REQUEST;
      return ResponseEntity.status(errorStatus).body(response);
    }
    return ResponseEntity.ok(response);
  }

  private boolean isNotFoundError(String error) {
    return StringUtils.hasText(error) && error.toLowerCase(Locale.ROOT).contains("not found");
  }
}
