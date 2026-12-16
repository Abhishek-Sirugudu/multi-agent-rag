package com.prashant.springai.rag.utils;

import com.prashant.springai.rag.model.AgentRoute;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class AgentRouteHeuristicResolver {

  private static final Set<String> POLICY_KEYWORDS = Set.of(
    "policy", "return policy", "refund policy", "shipping policy", "cancellation policy", "warranty", "terms"
  );
  private static final Set<String> ORDER_KEYWORDS = Set.of(
    "order", "track", "tracking", "status", "cancel", "delivery", "ship", "shipped", "delivered"
  );
  private static final List<Pattern> POLICY_PATTERNS = compileWordPatterns(POLICY_KEYWORDS);
  private static final List<Pattern> ORDER_PATTERNS = compileWordPatterns(ORDER_KEYWORDS);

  private AgentRouteHeuristicResolver() {
  }

  public static AgentRoute resolve(String question, String orderNumber) {
    String normalizedQuestion = question == null ? "" : question.toLowerCase();
    boolean policyIntent = matchesAny(normalizedQuestion, POLICY_PATTERNS);
    boolean transactionalIntent = StringUtils.hasText(orderNumber) || matchesAny(normalizedQuestion, ORDER_PATTERNS);

    if (policyIntent && transactionalIntent) {
      return AgentRoute.COMBINED;
    }
    if (policyIntent) {
      return AgentRoute.RAG;
    }
    if (transactionalIntent) {
      return AgentRoute.TOOLS;
    }
    return AgentRoute.GENERAL;
  }

  private static List<Pattern> compileWordPatterns(Set<String> keywords) {
    return keywords.stream()
      .map(keyword -> Pattern.compile("\\b" + Pattern.quote(keyword) + "\\b"))
      .toList();
  }

  private static boolean matchesAny(String text, List<Pattern> patterns) {
    for (Pattern pattern : patterns) {
      if (pattern.matcher(text).find()) {
        return true;
      }
    }
    return false;
  }
}
