package com.prashant.springai.rag.service;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.mapper.OrderMapper;
import com.prashant.springai.rag.model.Order;
import com.prashant.springai.rag.model.OrderStatus;
import com.prashant.springai.rag.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderServiceMutationTest {

  @Test
  void createOrderUsesDatabaseSequenceSupportingFivePlusDigits() {
    OrderRepository repo = mock(OrderRepository.class);
    OrderMapper mapper = mock(OrderMapper.class);
    when(repo.nextOrderSequence()).thenReturn(10000L);
    when(repo.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    when(mapper.toDto(any(Order.class))).thenAnswer(inv -> {
      Order o = inv.getArgument(0);
      return new OrderDTO(UUID.randomUUID(), o.getOrderNumber(), o.getCustomerId(), o.getCustomerName(),
        o.getProductName(), o.getQuantity(), o.getUnitPrice(), Instant.now(), o.getStatus(), o.getDeliveryInfo());
    });

    OrderService service = new OrderService(repo, mapper, new ConcurrentMapCacheManager(CacheConfig.ORDER_READ_CACHE));
    OrderDTO created = service.createOrder("CUST-001", "Alice", "Laptop", 1, new BigDecimal("899.99"), OrderStatus.CREATED, "Berlin");

    assertThat(created.orderNumber()).isEqualTo("ORD-10000");
  }

  @Test
  void cancelOrderUpdatesStatusAndEvictsCache() {
    OrderRepository repo = mock(OrderRepository.class);
    OrderMapper mapper = mock(OrderMapper.class);
    Order order = new Order("ORD-0001", "Alice", "Laptop", 1, new BigDecimal("899.99"), OrderStatus.CREATED, "Berlin");
    when(repo.findByOrderNumber("ORD-0001")).thenReturn(Optional.of(order));
    when(repo.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    when(mapper.toDto(any(Order.class))).thenAnswer(inv -> {
      Order o = inv.getArgument(0);
      return new OrderDTO(UUID.randomUUID(), o.getOrderNumber(), o.getCustomerId(), o.getCustomerName(),
        o.getProductName(), o.getQuantity(), o.getUnitPrice(), Instant.now(), o.getStatus(), o.getDeliveryInfo());
    });

    ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(
      CacheConfig.ORDER_READ_CACHE, CacheConfig.ORDER_LLM_RESPONSE_CACHE);
    Cache readCache = cacheManager.getCache(CacheConfig.ORDER_READ_CACHE);
    readCache.put("ORD-0001", new OrderDTO(UUID.randomUUID(), "ORD-0001", null, "Alice", "Laptop", 1,
      new BigDecimal("899.99"), Instant.now(), OrderStatus.CREATED, "Berlin"));

    OrderService service = new OrderService(repo, mapper, cacheManager);
    OrderDTO cancelled = service.cancelOrder("ORD-0001");

    assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
    assertThat(readCache.get("ORD-0001")).isNull();
  }

  @Test
  void cancelAndDeliveryUpdateRejectShippedOrDeliveredOrders() {
    OrderRepository repo = mock(OrderRepository.class);
    OrderMapper mapper = mock(OrderMapper.class);
    Order shipped = new Order("ORD-0003", "Charlie", "Monitor", 1, new BigDecimal("329.00"), OrderStatus.SHIPPED, "USA");
    Order delivered = new Order("ORD-0004", "Dana", "Mouse", 1, new BigDecimal("49.00"), OrderStatus.DELIVERED, "UK");
    when(repo.findByOrderNumber("ORD-0003")).thenReturn(Optional.of(shipped));
    when(repo.findByOrderNumber("ORD-0004")).thenReturn(Optional.of(delivered));

    OrderService service = new OrderService(repo, mapper, new ConcurrentMapCacheManager(CacheConfig.ORDER_READ_CACHE));

    assertThatThrownBy(() -> service.cancelOrder("ORD-0003"))
      .isInstanceOf(BusinessValidationException.class);
    assertThatThrownBy(() -> service.cancelOrder("ORD-0004"))
      .isInstanceOf(BusinessValidationException.class);
    assertThatThrownBy(() -> service.updateDelivery("ORD-0003", "New address"))
      .isInstanceOf(BusinessValidationException.class);
  }
}
