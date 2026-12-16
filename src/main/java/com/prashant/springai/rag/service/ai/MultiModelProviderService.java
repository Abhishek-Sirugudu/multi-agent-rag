package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.exception.LlmTimeoutException;
import com.prashant.springai.rag.security.SecurityContextHelper;
import com.prashant.springai.rag.utils.AIProviderConstants;
import com.prashant.springai.rag.utils.OutputGuardrailSanitizer;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@Service
@Getter
@Slf4j
@RequiredArgsConstructor
public class MultiModelProviderService {

  private final Map<String, ChatClient> chatClients;
  private final ExecutorService llmExecutor = createBoundedExecutor();

  @Value("${app.ai.llm-timeout-seconds:120}")
  private long llmTimeoutSeconds = 120;

  private static ExecutorService createBoundedExecutor() {
    AtomicInteger threadCounter = new AtomicInteger(1);
    ThreadFactory factory = runnable -> {
      Thread thread = new Thread(runnable, "llm-call-" + threadCounter.getAndIncrement());
      thread.setDaemon(true);
      return thread;
    };
    return new ThreadPoolExecutor(
      8,
      16,
      60L,
      TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(64),
      factory,
      new ThreadPoolExecutor.AbortPolicy()
    );
  }

  @PreDestroy
  void shutdownExecutor() {
    llmExecutor.shutdownNow();
  }

  @PostConstruct
  void logRegisteredProviders() {
    log.info("Registered AI chat providers: {}", chatClients.keySet().stream().sorted().toList());
  }

  public ChatClient getChatClient(String aiProvider) {
    if (StringUtils.hasText(aiProvider)) {
      String normalizedProvider = aiProvider.trim().toLowerCase(Locale.ROOT);
      ChatClient client = chatClients.get(normalizedProvider);
      if (client == null) {
        throw new InvalidInputException(
          "Unknown or unconfigured ai-provider '" + aiProvider.trim()
            + "'. Available providers: " + chatClients.keySet().stream().sorted().toList()
        );
      }
      log.info("Chat client selected for provider: {}", normalizedProvider);
      return client;
    }

    ChatClient client = Optional.ofNullable(chatClients.get(AIProviderConstants.OLLAMA))
      .or(() -> Optional.ofNullable(chatClients.get(AIProviderConstants.OPENAI)))
      .or(() -> chatClients.values().stream().findFirst())
      .orElseThrow(() -> new IllegalStateException(
        "No ChatClient beans are configured. Add at least one provider under spring.ai.openai or spring.ai.providers.*."
      ));

    log.info("Chat client selected for default provider: {}",
      chatClients.containsKey(AIProviderConstants.OLLAMA) ? AIProviderConstants.OLLAMA : "fallback");
    return client;
  }

  public <T> T executeWithTimeoutOrThrow(String operationName, Supplier<T> supplier) {
    Map<String, String> callerMdc = MDC.getCopyOfContextMap();
    SecurityContext callerSecurityContext = SecurityContextHolder.getContext();
    Future<T> future = llmExecutor.submit(() -> {
      Map<String, String> previousMdc = MDC.getCopyOfContextMap();
      SecurityContext previousSecurityContext = SecurityContextHolder.getContext();
      try {
        if (callerMdc != null) {
          MDC.setContextMap(callerMdc);
        } else {
          MDC.clear();
        }
        SecurityContextHolder.setContext(callerSecurityContext);
        return supplier.get();
      } finally {
        SecurityContextHolder.setContext(previousSecurityContext);
        if (previousMdc != null) {
          MDC.setContextMap(previousMdc);
        } else {
          MDC.clear();
        }
      }
    });

    try {
      return future.get(llmTimeoutSeconds, TimeUnit.SECONDS);
    } catch (TimeoutException ex) {
      future.cancel(true);
      String message = "LLM request timed out after " + llmTimeoutSeconds + " seconds during " + operationName + ".";
      log.error(message);
      throw new LlmTimeoutException(message, ex);
    } catch (InterruptedException ex) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw new LlmTimeoutException("LLM request interrupted during " + operationName + ".", ex);
    } catch (ExecutionException ex) {
      Throwable cause = ex.getCause();
      if (cause instanceof RuntimeException runtimeCause) {
        throw runtimeCause;
      }
      throw new RuntimeException("LLM execution failed during " + operationName + ".", cause);
    }
  }

  public LlmCallResult executeLlmCall(String operationName, Supplier<String> supplier) {
    try {
      String content = executeWithTimeoutOrThrow(operationName, supplier);
      if (!StringUtils.hasText(content)) {
        log.warn("LLM returned empty content during {}.", operationName);
        return LlmCallResult.empty("LLM returned an empty response.");
      }
      return LlmCallResult.success(OutputGuardrailSanitizer.redact(content));
    } catch (NonTransientAiException | InvalidInputException ex) {
      throw ex;
    } catch (LlmTimeoutException ex) {
      return LlmCallResult.timeout(ex.getMessage());
    } catch (RuntimeException ex) {
      log.warn("LLM call failed during {}.", operationName, ex);
      return LlmCallResult.upstreamError("AI provider request failed during " + operationName + ".");
    }
  }
}
