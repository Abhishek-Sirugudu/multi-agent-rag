package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.utils.AIProviderConstants;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;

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
}
