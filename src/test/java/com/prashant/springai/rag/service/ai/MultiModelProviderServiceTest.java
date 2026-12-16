package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.exception.LlmTimeoutException;
import com.prashant.springai.rag.utils.AIProviderConstants;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MultiModelProviderServiceTest {

  @Test
  void defaultsToOllamaWhenHeaderIsAbsent() {
    ChatClient ollama = mock(ChatClient.class);
    ChatClient openai = mock(ChatClient.class);
    MultiModelProviderService service = new MultiModelProviderService(Map.of(
      AIProviderConstants.OLLAMA, ollama,
      AIProviderConstants.OPENAI, openai
    ));

    assertThat(service.getChatClient(null)).isSameAs(ollama);
    assertThat(service.getChatClient("   ")).isSameAs(ollama);
  }

  @Test
  void throwsInvalidInputExceptionForUnknownProvider() {
    ChatClient ollama = mock(ChatClient.class);
    MultiModelProviderService service = new MultiModelProviderService(Map.of(
      AIProviderConstants.OLLAMA, ollama
    ));

    assertThatThrownBy(() -> service.getChatClient("unknown-provider"))
      .isInstanceOf(InvalidInputException.class)
      .hasMessageContaining("unknown-provider");
  }

  @Test
  void cancelsRunningTaskOnTimeoutAndThrowsLlmTimeoutException() throws InterruptedException {
    MultiModelProviderService service = new MultiModelProviderService(Map.of());
    ReflectionTestUtils.setField(service, "llmTimeoutSeconds", 1L);

    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch interrupted = new CountDownLatch(1);
    AtomicBoolean wasInterrupted = new AtomicBoolean(false);

    assertThatThrownBy(() -> service.executeWithTimeoutOrThrow("slow op", () -> {
      started.countDown();
      try {
        Thread.sleep(5000);
      } catch (InterruptedException ex) {
        wasInterrupted.set(true);
        interrupted.countDown();
        Thread.currentThread().interrupt();
      }
      return "done";
    })).isInstanceOf(LlmTimeoutException.class);

    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(wasInterrupted).isTrue();
  }

  @Test
  void propagatesMdcToWorkerThread() {
    MultiModelProviderService service = new MultiModelProviderService(Map.of());
    AtomicReference<String> capturedMdc = new AtomicReference<>();
    MDC.put("requestId", "req-123");
    try {
      String result = service.executeWithTimeoutOrThrow("mdc op", () -> {
        capturedMdc.set(MDC.get("requestId"));
        return "ok";
      });
      assertThat(result).isEqualTo("ok");
      assertThat(capturedMdc.get()).isEqualTo("req-123");
    } finally {
      MDC.clear();
    }
  }
}
