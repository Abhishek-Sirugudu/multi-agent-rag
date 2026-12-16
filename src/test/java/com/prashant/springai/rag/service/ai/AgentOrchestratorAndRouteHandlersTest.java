package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.dto.AgentQueryRequest;
import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.dto.SourceCitation;
import com.prashant.springai.rag.model.AgentClassificationResult;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.AgentRoute;
import com.prashant.springai.rag.service.ai.route.AgentRouteHandler;
import com.prashant.springai.rag.service.ai.route.RagRouteHandler;
import com.prashant.springai.rag.service.ai.route.ToolsRouteHandler;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentOrchestratorAndRouteHandlersTest {

  @Test
  void ragRouteHandlerReturnsAnswerWithSources() {
    RAGQueryService ragQueryService = mock(RAGQueryService.class);
    when(ragQueryService.askQuestionWithAgentIntentWithSources("Return policy?", "ollama", AgentIntent.POLICY))
      .thenReturn(new RagAnswerResult("30 days", List.of(new SourceCitation("policy.pdf", "id-1", 0.9, 1))));

    RagRouteHandler handler = new RagRouteHandler(ragQueryService);
    AgentQueryResponse response = handler.handle("Return policy?", null, AgentIntent.POLICY, "ollama");

    assertThat(handler.route()).isEqualTo(AgentRoute.RAG);
    assertThat(response.success()).isTrue();
    assertThat(response.answer()).isEqualTo("30 days");
    assertThat(response.sources()).hasSize(1);
  }

  @Test
  void toolsRouteHandlerRequiresOrderNumberAndDelegatesWhenPresent() {
    LLMOrderTrackingService trackingService = mock(LLMOrderTrackingService.class);
    when(trackingService.getOrderInformationFromLLM("ORD-10001", "Where is ORD-10001?", "ollama"))
      .thenReturn("Order ORD-10001 is SHIPPED.");

    ToolsRouteHandler handler = new ToolsRouteHandler(trackingService);
    assertThat(handler.route()).isEqualTo(AgentRoute.TOOLS);

    AgentQueryResponse missing = handler.handle("Where is my order?", null, AgentIntent.NONE, "ollama");
    assertThat(missing.success()).isFalse();
    assertThat(missing.error()).contains("ORD-0001");

    AgentQueryResponse ok = handler.handle("Where is ORD-10001?", "ORD-10001", AgentIntent.NONE, "ollama");
    assertThat(ok.success()).isTrue();
    assertThat(ok.answer()).isEqualTo("Order ORD-10001 is SHIPPED.");
  }

  @Test
  void orchestratorExtractsOrderNumberAndDispatchesToMatchingHandler() {
    AgentClassificationService classifier = mock(AgentClassificationService.class);
    when(classifier.classify("Status of ord-10002?", "ORD-10002", "ollama"))
      .thenReturn(new AgentClassificationResult(AgentRoute.TOOLS, AgentIntent.NONE));

    AgentRouteHandler toolsHandler = mock(AgentRouteHandler.class);
    when(toolsHandler.handle("Status of ord-10002?", "ORD-10002", AgentIntent.NONE, "ollama"))
      .thenReturn(new AgentQueryResponse(true, "TOOLS", "In transit", null));

    AgentOrchestratorService orchestrator = new AgentOrchestratorService(
      classifier,
      Map.of(AgentRoute.TOOLS, toolsHandler)
    );

    AgentQueryResponse response = orchestrator.process(new AgentQueryRequest("Status of ord-10002?"), "ollama");
    assertThat(response.success()).isTrue();
    assertThat(response.route()).isEqualTo("TOOLS");
    assertThat(response.answer()).isEqualTo("In transit");
  }
}
