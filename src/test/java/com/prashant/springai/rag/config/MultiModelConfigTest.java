package com.prashant.springai.rag.config;

import com.prashant.springai.rag.utils.AIProviderConstants;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.ResponseErrorHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MultiModelConfigTest {

  private ApplicationContextRunner baseRunner() {
    return new ApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(
        RestClientAutoConfiguration.class,
        OpenAiChatAutoConfiguration.class
      ))
      .withUserConfiguration(MultiModelConfig.class)
      .withBean(ChatMemory.class, () -> mock(ChatMemory.class))
      .withBean(ToolCallingManager.class, () -> mock(ToolCallingManager.class))
      .withBean(RetryTemplate.class, RetryTemplate::new)
      .withBean(ResponseErrorHandler.class, DefaultResponseErrorHandler::new)
      .withPropertyValues(
        "spring.ai.openai.chat.enabled=true",
        "spring.ai.openai.chat.options.model=gpt-4o-mini",
        "spring.ai.openai.chat.options.max-tokens=500",
        "spring.ai.providers.gemini.model=gemini-2.5-flash",
        "spring.ai.providers.gemini.max-tokens=750",
        "spring.ai.providers.gemini.base-url=https://generativelanguage.googleapis.com/v1beta",
        "spring.ai.providers.gemini.completion-path=/openai/chat/completions",
        "spring.ai.providers.groq.model=llama-3.1-8b-instant",
        "spring.ai.providers.groq.max-tokens=500",
        "spring.ai.providers.groq.base-url=https://api.groq.com/openai/v1",
        "spring.ai.providers.groq.completion-path=/chat/completions",
        "spring.ai.providers.ollama.api-key=",
        "spring.ai.providers.ollama.model=llama3.2:3b",
        "spring.ai.providers.ollama.max-tokens=500",
        "spring.ai.providers.ollama.base-url=http://localhost:11434/v1",
        "spring.ai.providers.ollama.completion-path=/chat/completions"
      );
  }

  @Test
  void openAiChatClientBeanExistsWhenOpenAiKeyIsProvided() {
    baseRunner()
      .withPropertyValues(
        "spring.ai.openai.api-key=test-openai-key",
        "spring.ai.providers.gemini.api-key=",
        "spring.ai.providers.groq.api-key="
      )
      .run(context -> {
        assertThat(context).hasNotFailed();
        assertThat(context).hasBean(AIProviderConstants.OPENAI);
        assertThat(context.getBean(AIProviderConstants.OPENAI, ChatClient.class)).isNotNull();
      });
  }

  @Test
  void geminiAndGroqBeansAreSkippedWhenApiKeysAreBlank() {
    baseRunner()
      .withPropertyValues(
        "spring.ai.openai.api-key=test-openai-key",
        "spring.ai.providers.gemini.api-key=",
        "spring.ai.providers.groq.api-key=   "
      )
      .run(context -> {
        assertThat(context).hasNotFailed();
        assertThat(context).doesNotHaveBean(AIProviderConstants.GEMINI);
        assertThat(context).doesNotHaveBean(AIProviderConstants.GROQ);
        assertThat(context).hasBean(AIProviderConstants.OLLAMA);
      });
  }

  @Test
  void geminiAndGroqBeansAreCreatedWhenApiKeysAreProvided() {
    baseRunner()
      .withPropertyValues(
        "spring.ai.openai.api-key=test-openai-key",
        "spring.ai.providers.gemini.api-key=test-gemini-key",
        "spring.ai.providers.groq.api-key=test-groq-key"
      )
      .run(context -> {
        assertThat(context).hasNotFailed();
        assertThat(context).hasBean(AIProviderConstants.GEMINI);
        assertThat(context).hasBean(AIProviderConstants.GROQ);
      });
  }

  @Test
  void failsWithClearMessageWhenOpenAiKeyIsMissing() {
    baseRunner()
      .withPropertyValues(
        "spring.ai.openai.api-key=",
        "spring.ai.providers.gemini.api-key=",
        "spring.ai.providers.groq.api-key="
      )
      .run(context -> {
        assertThat(context).hasFailed();
        assertThat(context.getStartupFailure())
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasStackTraceContaining("OPEN_API_KEY");
      });
  }

  @Test
  void failsFastWhenMaxTokensPlaceholderCannotBeResolved() {
    baseRunner()
      .withPropertyValues(
        "spring.ai.openai.api-key=test-openai-key",
        "spring.ai.providers.gemini.api-key=",
        "spring.ai.providers.groq.api-key=",
        "spring.ai.providers.ollama.max-tokens=0"
      )
      .run(context -> {
        assertThat(context).hasFailed();
        assertThat(context.getStartupFailure())
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasStackTraceContaining("max-tokens");
      });
  }
}
