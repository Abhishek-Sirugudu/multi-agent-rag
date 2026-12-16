package com.prashant.springai.rag.dto;

import com.prashant.springai.rag.model.OrderStatus;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Minimized order view sent to LLMs so customer PII (name, full address) never leaves the boundary.
 */
public record OrderPromptSummary(
  String orderNumber,
  String productName,
  int quantity,
  BigDecimal unitPrice,
  Instant createdAt,
  OrderStatus status,
  String deliverySummary
) {
  public static OrderPromptSummary from(OrderDTO order) {
    String summary = StringUtils.hasText(order.deliveryInfo())
      ? "Delivery details on file"
      : "No delivery details provided";
    return new OrderPromptSummary(
      order.orderNumber(),
      order.productName(),
      order.quantity(),
      order.unitPrice(),
      order.createdAt(),
      order.status(),
      summary
    );
  }
}
