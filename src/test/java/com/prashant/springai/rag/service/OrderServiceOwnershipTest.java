package com.prashant.springai.rag.service;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.exception.ResourceNotFoundException;
import com.prashant.springai.rag.mapper.OrderMapper;
import com.prashant.springai.rag.model.Order;
import com.prashant.springai.rag.model.OrderStatus;
import com.prashant.springai.rag.repository.OrderRepository;
import com.prashant.springai.rag.security.ApiPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderServiceOwnershipTest {

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  private OrderService createService(OrderRepository repo, OrderMapper mapper) {
    return new OrderService(repo, mapper, new ConcurrentMapCacheManager(CacheConfig.ORDER_READ_CACHE));
  }

  @Test
  void userCanReadOwnOrderButGetsNotFoundForAnotherCustomersOrder() {
    OrderRepository repo = mock(OrderRepository.class);
    OrderMapper mapper = mock(OrderMapper.class);

    Order ord1 = new Order("ORD-0001", "Alice", "Laptop", 1, new BigDecimal("899.99"), OrderStatus.CREATED, "Berlin");
    ord1.setCustomerId("CUST-001");
    OrderDTO dto1 = new OrderDTO(UUID.randomUUID(), "ORD-0001", "CUST-001", "Alice", "Laptop", 1, new BigDecimal("899.99"), Instant.now(), OrderStatus.CREATED, "Berlin");

    Order ord2 = new Order("ORD-0002", "Bob", "Keyboard", 2, new BigDecimal("129.50"), OrderStatus.PROCESSING, "Delhi");
    ord2.setCustomerId("CUST-002");
    OrderDTO dto2 = new OrderDTO(UUID.randomUUID(), "ORD-0002", "CUST-002", "Bob", "Keyboard", 2, new BigDecimal("129.50"), Instant.now(), OrderStatus.PROCESSING, "Delhi");

    when(repo.findByOrderNumber("ORD-0001")).thenReturn(Optional.of(ord1));
    when(mapper.toDto(ord1)).thenReturn(dto1);
    when(repo.findByOrderNumber("ORD-0002")).thenReturn(Optional.of(ord2));
    when(mapper.toDto(ord2)).thenReturn(dto2);

    ApiPrincipal user1 = new ApiPrincipal("user-1", Set.of("USER"), "CUST-001");
    SecurityContextHolder.getContext().setAuthentication(
      new UsernamePasswordAuthenticationToken(user1, null, List.of(new SimpleGrantedAuthority("ROLE_USER")))
    );

    OrderService service = createService(repo, mapper);
    assertThat(service.getOrderByNumber("ORD-0001").orderNumber()).isEqualTo("ORD-0001");

    assertThatThrownBy(() -> service.getOrderByNumber("ORD-0002"))
      .isInstanceOf(ResourceNotFoundException.class)
      .hasMessageContaining("Order not found");
  }

  @Test
  void adminCanReadAnyCustomersOrder() {
    OrderRepository repo = mock(OrderRepository.class);
    OrderMapper mapper = mock(OrderMapper.class);

    Order ord2 = new Order("ORD-0002", "Bob", "Keyboard", 2, new BigDecimal("129.50"), OrderStatus.PROCESSING, "Delhi");
    ord2.setCustomerId("CUST-002");
    OrderDTO dto2 = new OrderDTO(UUID.randomUUID(), "ORD-0002", "CUST-002", "Bob", "Keyboard", 2, new BigDecimal("129.50"), Instant.now(), OrderStatus.PROCESSING, "Delhi");

    when(repo.findByOrderNumber("ORD-0002")).thenReturn(Optional.of(ord2));
    when(mapper.toDto(ord2)).thenReturn(dto2);

    ApiPrincipal admin = new ApiPrincipal("admin-1", Set.of("ADMIN"), null);
    SecurityContextHolder.getContext().setAuthentication(
      new UsernamePasswordAuthenticationToken(admin, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
    );

    OrderService service = createService(repo, mapper);
    assertThat(service.getOrderByNumber("ORD-0002").orderNumber()).isEqualTo("ORD-0002");
  }
}
