package com.prashant.springai.rag.repository;

import com.prashant.springai.rag.model.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {
  Optional<Order> findByOrderNumber(String orderNumber);

  @Query(value = "SELECT nextval('public.order_number_seq')", nativeQuery = true)
  long nextOrderSequence();
}
