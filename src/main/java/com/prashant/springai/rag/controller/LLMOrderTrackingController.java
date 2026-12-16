package com.prashant.springai.rag.controller;

import com.prashant.springai.rag.dto.OrderTrackingRequest;
import com.prashant.springai.rag.service.ai.LLMOrderTrackingService;
import com.prashant.springai.rag.utils.AIProviderConstants;
import com.prashant.springai.rag.utils.InputSanitizer;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/order-tracking")
@AllArgsConstructor
public class LLMOrderTrackingController {
  private final LLMOrderTrackingService orderTrackingService;

  @GetMapping
  public String getOrderTracking(
    @RequestParam String orderNumber,
    @RequestParam String userMessage,
    @RequestHeader(value = AIProviderConstants.AI_PROVIDER_HEADER, required = false, defaultValue = AIProviderConstants.OLLAMA) String aiProvider
  ) {
    return orderTrackingService.getOrderInformationFromLLM(
      InputSanitizer.sanitize(orderNumber),
      InputSanitizer.sanitize(userMessage),
      aiProvider
    );
  }

  @PostMapping
  public String postOrderTracking(
    @Valid @RequestBody OrderTrackingRequest request,
    @RequestHeader(value = AIProviderConstants.AI_PROVIDER_HEADER, required = false, defaultValue = AIProviderConstants.OLLAMA) String aiProvider
  ) {
    return orderTrackingService.getOrderInformationFromLLM(
      InputSanitizer.sanitize(request.orderNumber()),
      InputSanitizer.sanitize(request.userMessage()),
      aiProvider
    );
  }
}
