package com.prashant.springai.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OrderTrackingRequest(
  @NotBlank(message = "orderNumber is required")
  String orderNumber,
  @NotBlank(message = "userMessage is required")
  @Size(max = 2000, message = "userMessage must not exceed 2000 characters")
  String userMessage
) {
}
