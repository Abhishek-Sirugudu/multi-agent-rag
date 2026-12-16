package com.prashant.springai.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RagQueryRequest(
  @NotBlank(message = "Question is required")
  @Size(max = 2000, message = "Question must not exceed 2000 characters")
  String question
) {
}
