package com.prashant.springai.rag.utils;

import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.AgentRoute;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class AgentIntentHeuristicResolver {

  private static final Set<String> POLICY_KEYWORDS = Set.of(
    "policy", "return", "refund", "shipping", "warranty", "terms"
  );
  private static final Set<String> EMPLOYEE_KEYWORDS = Set.of(
    "employee", "handbook", "hr", "leave", "benefits", "payroll", "internal"
  );
  private static final List<Pattern> POLICY_PATTERNS = compileWordPatterns(POLICY_KEYWORDS);
  private static final List<Pattern> EMPLOYEE_PATTERNS = compileWordPatterns(EMPLOYEE_KEYWORDS);

  private AgentIntentHeuristicResolver() {
  }

  public static AgentIntent resolve(String question, AgentRoute route) {
    if (route == AgentRoute.TOOLS || route == AgentRoute.GENERAL) {
      return AgentIntent.NONE;
    }

    String normalizedQuestion = question == null ? "" : question.toLowerCase();
    boolean policyIntent = matchesAny(normalizedQuestion, POLICY_PATTERNS);
    boolean employeeIntent = matchesAny(normalizedQuestion, EMPLOYEE_PATTERNS);

    if (policyIntent && employeeIntent) {
      return AgentIntent.POLICY_AND_EMPLOYEE;
    }
    if (employeeIntent) {
      return AgentIntent.EMPLOYEE_HANDBOOK;
    }
    return AgentIntent.POLICY;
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
