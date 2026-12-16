package com.prashant.springai.rag.controller;

import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.GlobalExceptionHandler;
import com.prashant.springai.rag.model.OrderStatus;
import com.prashant.springai.rag.security.SecurityConfig;
import com.prashant.springai.rag.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OrderController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
@TestPropertySource(properties = {
  "app.security.header-name=X-API-Key",
  "app.security.keys[0].name=user-1",
  "app.security.keys[0].sha256-hash=8c6976e5b5410415bde908bd4dee15dfb167a9c873fc4bb8a81f6f2ab448a918",
  "app.security.keys[0].roles[0]=USER",
  "app.security.keys[1].name=admin-1",
  "app.security.keys[1].sha256-hash=240be518fabd2724ddb6f04eeb1da5967448d7e831c08c8fa822809f74c720a9",
  "app.security.keys[1].roles[0]=ADMIN"
})
class OrderControllerWebMvcTest {

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private OrderService orderService;

  @Test
  void userCannotAccessAdminOrderEndpoints() throws Exception {
    mockMvc.perform(post("/orders/ORD-0001/cancel").header("X-API-Key", "admin"))
      .andExpect(status().isForbidden());

    mockMvc.perform(put("/orders/ORD-0001/delivery")
        .header("X-API-Key", "admin")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"deliveryInfo\":\"Updated warehouse\"}"))
      .andExpect(status().isForbidden());
  }

  @Test
  void adminCanCancelAndUpdateDeliveryAndShippedReturns422() throws Exception {
    OrderDTO cancelled = new OrderDTO(UUID.randomUUID(), "ORD-0001", "CUST-001", "Alice", "Laptop",
      1, new BigDecimal("899.99"), Instant.now(), OrderStatus.CANCELLED, "Berlin");
    when(orderService.cancelOrder("ORD-0001")).thenReturn(cancelled);

    mockMvc.perform(post("/orders/ORD-0001/cancel").header("X-API-Key", "admin123"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("CANCELLED"));

    when(orderService.cancelOrder("ORD-0003"))
      .thenThrow(new BusinessValidationException("Since the order is SHIPPED, it cannot be cancelled."));

    mockMvc.perform(post("/orders/ORD-0003/cancel").header("X-API-Key", "admin123"))
      .andExpect(status().isUnprocessableEntity())
      .andExpect(jsonPath("$.code").value("BUSINESS_VALIDATION_ERROR"));
  }
}
