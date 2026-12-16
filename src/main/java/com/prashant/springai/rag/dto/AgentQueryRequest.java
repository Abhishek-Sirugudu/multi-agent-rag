package com.prashant.springai.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AgentQueryRequest(
  @NotBlank(message = "query is required")
  @Size(max = 2000, message = "query must not exceed 2000 characters")
  String query
) {
}
