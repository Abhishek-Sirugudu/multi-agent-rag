package com.prashant.springai.rag.service.ai.route;

import com.prashant.springai.rag.dto.AgentQueryResponse;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.exception.InvalidInputException;
import com.prashant.springai.rag.model.AgentIntent;
import com.prashant.springai.rag.model.AgentRoute;
import com.prashant.springai.rag.service.ai.MultiModelProviderService;
import com.prashant.springai.rag.utils.PromptReaderUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@Slf4j
public class GeneralRouteHandler implements AgentRouteHandler {

  private static final String GENERAL_SYSTEM_PROMPT_PATH = "classpath:prompts/system-prompts/general-system.txt";

  private final MultiModelProviderService multiModelProviderService;
  private final ResourceLoader resourceLoader;

  @Value("${app.ai.general-provider:}")
  private String configuredGeneralProvider;

  @Autowired
  public GeneralRouteHandler(MultiModelProviderService multiModelProviderService, ResourceLoader resourceLoader) {
    this.multiModelProviderService = multiModelProviderService;
    this.resourceLoader = resourceLoader;
  }

  public GeneralRouteHandler(MultiModelProviderService multiModelProviderService) {
    this(multiModelProviderService, new DefaultResourceLoader());
  }

  @Override
  public AgentRoute route() {
    return AgentRoute.GENERAL;
  }

  @Override
  public AgentQueryResponse handle(String question, String orderNumber, AgentIntent intent, String aiProvider) {
    String effectiveProvider = StringUtils.hasText(aiProvider)
      ? aiProvider
      : (StringUtils.hasText(configuredGeneralProvider) ? configuredGeneralProvider : null);

    ChatClient baseClient;
    try {
      baseClient = multiModelProviderService.getChatClient(effectiveProvider);
    } catch (InvalidInputException | IllegalStateException ex) {
      log.warn("General route provider unavailable (requested='{}'): {}", effectiveProvider, ex.getMessage());
      return new AgentQueryResponse(false, route().name(), null, ex.getMessage());
    }

    String generalSystemPrompt = PromptReaderUtil.getPrompt(resourceLoader, GENERAL_SYSTEM_PROMPT_PATH);
    ChatClient generalClient = baseClient.mutate()
      .defaultSystem(generalSystemPrompt)
      .build();

    LlmCallResult result = multiModelProviderService.executeLlmCall(
      "general route response generation",
      () -> generalClient
        .prompt()
        .user(question)
        .call()
        .content()
    );

    if (!result.isSuccess()) {
      return new AgentQueryResponse(false, route().name(), null, result.errorMessage());
    }

    return new AgentQueryResponse(true, route().name(), result.content(), null);
  }
}
