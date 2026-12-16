package com.prashant.springai.rag.service;

import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.model.OrderStatus;
import com.prashant.springai.rag.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Component
@Profile("dev")
@Slf4j
@RequiredArgsConstructor
public class DevOrderSeeder {

  private final OrderRepository orderRepository;
  private final OrderService orderService;

  @EventListener(ApplicationReadyEvent.class)
  @Transactional
  public void loadInitialOrders() {
    if (orderRepository.count() > 0) {
      log.info("Orders already exist in DB. Skipping initial seed.");
      return;
    }

    orderService.createOrder("CUST-001", "Alice Johnson", "Laptop", 1, new BigDecimal("899.99"), OrderStatus.CREATED, "test 1234 Germany");
    orderService.createOrder("CUST-002", "Bob Smith", "Mechanical Keyboard", 2, new BigDecimal("129.50"), OrderStatus.PROCESSING, "test 5679 India");
    OrderDTO latestOrder = orderService.createOrder("CUST-003", "Charlie Davis", "27-inch Monitor", 1, new BigDecimal("329.00"), OrderStatus.SHIPPED, "test xyz USA");

    log.info("Initial dev orders loaded successfully. Latest seeded order number: {}", latestOrder.orderNumber());
  }
}
