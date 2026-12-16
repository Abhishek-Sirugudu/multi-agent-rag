package com.prashant.springai.rag.service;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.exception.ResourceNotFoundException;
import com.prashant.springai.rag.mapper.OrderMapper;
import com.prashant.springai.rag.model.Order;
import com.prashant.springai.rag.model.OrderStatus;
import com.prashant.springai.rag.repository.OrderRepository;
import com.prashant.springai.rag.security.ApiPrincipal;
import com.prashant.springai.rag.security.SecurityContextHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.regex.Pattern;

@Service
@Slf4j
@RequiredArgsConstructor
public class OrderService {

  private static final Pattern ORDER_NUMBER_PATTERN = Pattern.compile("^ORD-\\d{4,}$");
  private static final String ORDER_PREFIX = "ORD-";
  private final OrderRepository orderRepository;
  private final OrderMapper orderMapper;
  private final CacheManager cacheManager;

  @Transactional
  public OrderDTO createOrder(String customerName, String productName, int quantity, BigDecimal unitPrice, OrderStatus status, String deliveryInfo) {
    return createOrder(null, customerName, productName, quantity, unitPrice, status, deliveryInfo);
  }

  @Transactional
  public OrderDTO createOrder(String customerId, String customerName, String productName, int quantity, BigDecimal unitPrice, OrderStatus status, String deliveryInfo) {
    String orderNumber = generateNextOrderNumber();
    Order order = new Order(orderNumber, customerName, productName, quantity, unitPrice, status, deliveryInfo);
    order.setCustomerId(customerId);
    Order savedOrder = orderRepository.save(order);
    return orderMapper.toDto(savedOrder);
  }

  @Transactional(readOnly = true)
  public OrderDTO getOrderByNumber(String orderNumber) {
    String normalizedOrderNumber = validateAndNormalizeOrderNumber(orderNumber);
    Cache cache = cacheManager.getCache(CacheConfig.ORDER_READ_CACHE);
    if (cache != null) {
      OrderDTO cached = cache.get(normalizedOrderNumber, OrderDTO.class);
      if (cached != null) {
        log.info("[{}] HIT key={} -> returning cached order (DB not queried)",
          CacheConfig.ORDER_READ_CACHE, normalizedOrderNumber);
        enforceOwnership(cached, normalizedOrderNumber);
        return cached;
      }
      log.info("[{}] MISS key={} -> querying DB",
        CacheConfig.ORDER_READ_CACHE, normalizedOrderNumber);
    }

    OrderDTO result = orderMapper.toDto(getExistingOrder(normalizedOrderNumber));
    if (cache != null) {
      cache.put(normalizedOrderNumber, result);
      log.info("[{}] STORE key={}", CacheConfig.ORDER_READ_CACHE, normalizedOrderNumber);
    }
    enforceOwnership(result, normalizedOrderNumber);
    return result;
  }

  @Transactional
  public OrderDTO cancelOrder(String orderNumber) {
    String normalizedOrderNumber = validateAndNormalizeOrderNumber(orderNumber);
    Order order = getExistingOrder(normalizedOrderNumber);
    order.cancel();
    Order saved = orderRepository.save(order);
    evictOrderCaches(normalizedOrderNumber);
    return orderMapper.toDto(saved);
  }

  @Transactional
  public OrderDTO updateDelivery(String orderNumber, String deliveryInfo) {
    String normalizedOrderNumber = validateAndNormalizeOrderNumber(orderNumber);
    Order order = getExistingOrder(normalizedOrderNumber);
    order.addDeliveryInfo(deliveryInfo);
    Order saved = orderRepository.save(order);
    evictOrderCaches(normalizedOrderNumber);
    return orderMapper.toDto(saved);
  }

  private void evictOrderCaches(String normalizedOrderNumber) {
    Cache readCache = cacheManager.getCache(CacheConfig.ORDER_READ_CACHE);
    if (readCache != null) {
      readCache.evict(normalizedOrderNumber);
    }
    Cache llmCache = cacheManager.getCache(CacheConfig.ORDER_LLM_RESPONSE_CACHE);
    if (llmCache != null) {
      llmCache.clear();
    }
  }

  private void enforceOwnership(OrderDTO order, String normalizedOrderNumber) {
    ApiPrincipal principal = SecurityContextHelper.currentPrincipal();
    if (principal == null || principal.isAdmin()) {
      return;
    }
    if (principal.customerId() == null || !principal.customerId().equals(order.customerId())) {
      throw new ResourceNotFoundException("Order not found for order number " + normalizedOrderNumber + ".");
    }
  }

  private String normalizeOrderNumber(String orderNumber) {
    if (orderNumber == null) {
      return "";
    }
    return orderNumber.trim().replaceAll("[\\p{Punct}]+$", "");
  }

  private String validateAndNormalizeOrderNumber(String orderNumber) {
    String normalizedOrderNumber = normalizeOrderNumber(orderNumber);
    if (!ORDER_NUMBER_PATTERN.matcher(normalizedOrderNumber).matches()) {
      throw new InvalidInputException("Invalid order number format. Expected format: ORD-0003.");
    }
    return normalizedOrderNumber;
  }

  private Order getExistingOrder(String normalizedOrderNumber) {
    return orderRepository.findByOrderNumber(normalizedOrderNumber)
      .orElseThrow(() -> new ResourceNotFoundException("Order not found for order number " + normalizedOrderNumber + "."));
  }

  private String generateNextOrderNumber() {
    long sequence = orderRepository.nextOrderSequence();
    return String.format("%s%04d", ORDER_PREFIX, sequence);
  }
}
