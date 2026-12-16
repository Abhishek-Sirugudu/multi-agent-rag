package com.prashant.springai.rag.utils;

import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.AgentRoute;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class AgentHeuristicResolverTest {

  @ParameterizedTest
  @CsvSource({
    "'What is your membership fee?', '', GENERAL",
    "'Has my order been shipped?', '', TOOLS",
    "'Can you ship this faster?', '', TOOLS",
    "'What is the return policy?', '', RAG",
    "'What is the return policy for order ORD-0001?', 'ORD-0001', COMBINED",
    "'Tell me about three items in stock', '', GENERAL"
  })
  void routeResolverUsesWordBoundaries(String question, String orderNumber, AgentRoute expected) {
    assertThat(AgentRouteHeuristicResolver.resolve(question, orderNumber)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "'Tell me about three different topics', RAG, POLICY",
    "'What is the HR leave policy?', RAG, POLICY_AND_EMPLOYEE",
    "'What are the HR benefits?', RAG, EMPLOYEE_HANDBOOK",
    "'Where is my package?', TOOLS, NONE",
    "'Hello there', GENERAL, NONE"
  })
  void intentResolverUsesWordBoundaries(String question, AgentRoute route, AgentIntent expected) {
    assertThat(AgentIntentHeuristicResolver.resolve(question, route)).isEqualTo(expected);
  }
}
