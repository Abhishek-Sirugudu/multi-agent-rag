package com.prashant.springai.rag.controller;

import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.dto.UpdateDeliveryRequest;
import com.prashant.springai.rag.service.OrderService;
import com.prashant.springai.rag.utils.InputSanitizer;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
@AllArgsConstructor
public class OrderController {

  private final OrderService orderService;

  @PostMapping("/{orderNumber}/cancel")
  public ResponseEntity<OrderDTO> cancelOrder(@PathVariable("orderNumber") String orderNumber) {
    return ResponseEntity.ok(orderService.cancelOrder(InputSanitizer.sanitize(orderNumber)));
  }

  @PutMapping("/{orderNumber}/delivery")
  public ResponseEntity<OrderDTO> updateDelivery(
    @PathVariable("orderNumber") String orderNumber,
    @Valid @RequestBody UpdateDeliveryRequest request
  ) {
    return ResponseEntity.ok(orderService.updateDelivery(
      InputSanitizer.sanitize(orderNumber),
      InputSanitizer.sanitize(request.deliveryInfo())
    ));
  }
}
