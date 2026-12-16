package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.ToolsFunctionConfig;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.dto.OrderDTO;
import com.prashant.springai.rag.dto.OrderLookupResult;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.OrderStatus;
import com.prashant.springai.rag.service.OrderService;
import com.prashant.springai.rag.service.ai.route.CombinedRouteHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.io.DefaultResourceLoader;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderPrivacyMinimizationTest {

  private final OrderDTO sampleOrder = new OrderDTO(
    UUID.randomUUID(),
    "ORD-0001",
    "CUST-001",
    "Alice SecretName",
    "Laptop",
    1,
    new BigDecimal("899.99"),
    Instant.now(),
    OrderStatus.CREATED,
    "123 Private Street, Berlin"
  );

  @Test
  void toolResultOmitsCustomerNameAndFullAddress() {
    OrderService orderService = mock(OrderService.class);
    when(orderService.getOrderByNumber("ORD-0001")).thenReturn(sampleOrder);

    ToolsFunctionConfig tools = new ToolsFunctionConfig(orderService);
    OrderLookupResult result = tools.getOrderByNumber("ORD-0001");

    assertThat(result.found()).isTrue();
    assertThat(result.order().orderNumber()).isEqualTo("ORD-0001");
    assertThat(result.order().productName()).isEqualTo("Laptop");
    assertThat(result.order().deliverySummary()).isEqualTo("Delivery details on file");
    assertThat(result.order().toString())
      .doesNotContain("Alice SecretName")
      .doesNotContain("123 Private Street")
      .doesNotContain("CUST-001");
  }

  @Test
  void combinedRoutePromptOmitsCustomerNameAndFullAddress() {
    RAGQueryService ragService = mock(RAGQueryService.class);
    when(ragService.fetchRelevantContextWithAgentIntent(anyString(), any())).thenReturn("30-day return policy");

    OrderService orderService = mock(OrderService.class);
    when(orderService.getOrderByNumber("ORD-0001")).thenReturn(sampleOrder);

    ChatModel chatModel = mock(ChatModel.class);
    when(chatModel.call(any(Prompt.class)))
      .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Eligible for return.")))));

    MultiModelProviderService providerService = new MultiModelProviderService(
      Map.of("ollama", ChatClient.builder(chatModel).build())
    );

    CombinedRouteHandler handler = new CombinedRouteHandler(ragService, orderService, providerService, new DefaultResourceLoader());
    handler.handle("Can I return ORD-0001?", "ORD-0001", AgentIntent.POLICY, "ollama");

    ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
    verify(chatModel).call(promptCaptor.capture());
    String promptText = promptCaptor.getValue().getContents();
    assertThat(promptText)
      .contains("ORD-0001")
      .contains("Delivery details on file")
      .doesNotContain("Alice SecretName")
      .doesNotContain("123 Private Street")
      .doesNotContain("CUST-001");
  }
}
