package com.prashant.springai.rag.service.ai.route;

import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.AgentRoute;
import com.prashant.springai.rag.service.ai.MultiModelProviderService;
import com.prashant.springai.rag.utils.AIProviderConstants;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeneralRouteHandlerTest {

  @Test
  void generalQuestionUsesGeneralSystemPromptAndHonorsRequestedProvider() {
    ChatModel openaiModel = mock(ChatModel.class);
    when(openaiModel.call(any(Prompt.class))).thenReturn(
      new ChatResponse(List.of(new Generation(new AssistantMessage("Paris is the capital of France."))))
    );

    ChatClient contextRestrictedOpenAiClient = ChatClient.builder(openaiModel)
      .defaultSystem("Answer only using the supplied context. If not present, reply: I don't have information about that.")
      .build();

    MultiModelProviderService providerService = new MultiModelProviderService(
      Map.of(AIProviderConstants.OPENAI, contextRestrictedOpenAiClient)
    );
    GeneralRouteHandler handler = new GeneralRouteHandler(providerService);

    AgentQueryResponse response = handler.handle("What is the capital of France?", null, AgentIntent.NONE, AIProviderConstants.OPENAI);

    assertThat(response.success()).isTrue();
    assertThat(response.route()).isEqualTo(AgentRoute.GENERAL.name());
    assertThat(response.answer()).isEqualTo("Paris is the capital of France.");

    ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
    verify(openaiModel).call(promptCaptor.capture());
    List<Message> messages = promptCaptor.getValue().getInstructions();
    String systemText = messages.stream()
      .filter(m -> m instanceof SystemMessage)
      .map(Message::getText)
      .findFirst()
      .orElse("");
    assertThat(systemText).doesNotContain("Answer only using the supplied context");
  }

  @Test
  void returnsErrorResponseWhenProviderIsUnavailable() {
    MultiModelProviderService providerService = new MultiModelProviderService(Map.of());
    GeneralRouteHandler handler = new GeneralRouteHandler(providerService);

    AgentQueryResponse response = handler.handle("Hello", null, AgentIntent.NONE, "openai");

    assertThat(response.success()).isFalse();
    assertThat(response.route()).isEqualTo(AgentRoute.GENERAL.name());
    assertThat(response.error()).isNotBlank();
  }
}
