package com.prashant.springai.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateDeliveryRequest(
  @NotBlank(message = "deliveryInfo is required")
  @Size(max = 500, message = "deliveryInfo must not exceed 500 characters")
  String deliveryInfo
) {
}
