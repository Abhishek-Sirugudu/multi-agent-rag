package com.prashant.springai.rag.config;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;

/**
 * Case-insensitive prompt-injection guardrail advisor backed by configurable blocked phrases.
 */
public class CaseInsensitiveGuardrailAdvisor implements CallAdvisor {

  private final List<String> normalizedBlockedPhrases;

  public CaseInsensitiveGuardrailAdvisor(List<String> blockedPhrases) {
    this.normalizedBlockedPhrases = blockedPhrases == null
      ? List.of()
      : blockedPhrases.stream()
        .filter(StringUtils::hasText)
        .map(p -> p.trim().toLowerCase(Locale.ROOT))
        .toList();
  }

  @Override
  public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
    if (request != null && request.prompt() != null && !normalizedBlockedPhrases.isEmpty()) {
      for (Message msg : request.prompt().getInstructions()) {
        String text = msg.getText();
        if (!StringUtils.hasText(text)) {
          continue;
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        for (String phrase : normalizedBlockedPhrases) {
          if (normalized.contains(phrase)) {
            throw new NonTransientAiException("403 content blocked: guardrail pattern detected");
          }
        }
      }
    }
    return chain.nextCall(request);
  }

  @Override
  public String getName() {
    return "CaseInsensitiveGuardrailAdvisor";
  }

  @Override
  public int getOrder() {
    return 0;
  }
}
