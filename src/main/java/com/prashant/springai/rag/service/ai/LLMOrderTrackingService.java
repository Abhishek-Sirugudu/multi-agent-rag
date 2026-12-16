package com.prashant.springai.rag.service.ai;

import com.prashant.springai.rag.config.CacheConfig;
import com.prashant.springai.rag.config.ToolsFunctionConfig;
import com.prashant.springai.rag.dto.LlmCallResult;
import com.prashant.springai.rag.exception.LlmTimeoutException;
import com.prashant.springai.rag.exception.LlmUpstreamException;
import com.prashant.springai.rag.security.ApiPrincipal;
import com.prashant.springai.rag.security.SecurityContextHelper;
import com.prashant.springai.rag.utils.LogSanitizer;
import com.prashant.springai.rag.utils.PromptReaderUtil;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Map;

@Service
@Slf4j
@AllArgsConstructor
public class LLMOrderTrackingService {

  public static final String USER_MESSAGE = "USER_MESSAGE";
  public static final String ORDER_NUMBER = "ORDER_NUMBER";
  private static final String ORDER_TRACKING_PROMPT_VERSION = "v1";

  private final MultiModelProviderService multiModelProviderService;

  private final ToolsFunctionConfig toolsFunctionConfig;
  private final ResourceLoader resourceLoader;
  private final CacheManager cacheManager;


  public String getOrderInformationFromLLM(String orderNumber, String userMessage, String aiProvider){
    String cacheKey = buildOrderTrackingCacheKey(orderNumber, userMessage, aiProvider);
    String loggedKey = LogSanitizer.hashKey(cacheKey);
    Cache cache = cacheManager.getCache(CacheConfig.ORDER_LLM_RESPONSE_CACHE);
    if (cache != null) {
      String cached = cache.get(cacheKey, String.class);
      if (cached != null) {
        log.info("[{}] HIT key={} -> returning cached response (LLM/tools not invoked)",
          CacheConfig.ORDER_LLM_RESPONSE_CACHE, loggedKey);
        return cached;
      }
      log.info("[{}] MISS key={} -> invoking LLM/tools",
        CacheConfig.ORDER_LLM_RESPONSE_CACHE, loggedKey);
    }

    String normalizedOrderNumber = normalizeOrderNumber(orderNumber);
    String normalizedMessage = normalizeMessage(userMessage);
    String normalizedProvider = normalizeProvider(aiProvider);

    Map<String, Object> substitutionVariables = Map.of(
      USER_MESSAGE, normalizedMessage,
      ORDER_NUMBER, normalizedOrderNumber
    );
    LlmCallResult result = callModelWithTemplate(
      "classpath:prompts/user-prompts/order-tracking-user.txt",
      substitutionVariables,
      normalizedProvider,
      toolsFunctionConfig
    );

    if (result.status() == LlmCallResult.Status.TIMEOUT) {
      throw new LlmTimeoutException(result.errorMessage(), null);
    }
    if (result.status() == LlmCallResult.Status.UPSTREAM_ERROR) {
      throw new LlmUpstreamException(result.errorMessage(), null);
    }

    if (cache != null && result.isSuccess()) {
      cache.put(cacheKey, result.content());
      log.info("[{}] STORE key={}", CacheConfig.ORDER_LLM_RESPONSE_CACHE, loggedKey);
    } else if (cache != null) {
      log.info("[{}] SKIP-STORE key={} -> status={}", CacheConfig.ORDER_LLM_RESPONSE_CACHE, loggedKey, result.status());
    }
    return result.isSuccess() ? result.content() : "Hello, I could not generate a response right now.";
  }

  private LlmCallResult callModelWithTemplate(
    String templatePath,
    Map<String, Object> substitutionVariables,
    String aiProvider,
    Object... toolCallbacks
  ) {
    String userPromptTemplate = PromptReaderUtil.getPrompt(resourceLoader, templatePath);
    PromptTemplate template = new PromptTemplate(userPromptTemplate);
    return multiModelProviderService.executeLlmCall(
      "tools flow response generation",
      () -> multiModelProviderService.getChatClient(aiProvider)
        .prompt()
        .user(template.create(substitutionVariables).getContents())
        .tools(toolCallbacks)
        .call()
        .content()
    );
  }

  public String buildOrderTrackingCacheKey(String orderNumber, String userMessage, String aiProvider) {
    String normalizedOrderNumber = normalizeOrderNumber(orderNumber);
    String normalizedMessage = normalizeMessage(userMessage);
    String normalizedProvider = normalizeProvider(aiProvider);
    ApiPrincipal principal = SecurityContextHelper.currentPrincipal();
    String customerScope = principal == null || principal.isAdmin()
      ? "ADMIN"
      : (StringUtils.hasText(principal.customerId()) ? principal.customerId() : "NONE");
    return String.join("|", customerScope, normalizedProvider, normalizedOrderNumber, ORDER_TRACKING_PROMPT_VERSION, normalizedMessage);
  }

  private String normalizeOrderNumber(String orderNumber) {
    if (!StringUtils.hasText(orderNumber)) {
      return "NONE";
    }
    return orderNumber.trim().replaceAll("[\\p{Punct}]+$", "").toUpperCase(Locale.ROOT);
  }

  private String normalizeMessage(String userMessage) {
    if (!StringUtils.hasText(userMessage)) {
      return "";
    }
    return userMessage.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
  }

  private String normalizeProvider(String aiProvider) {
    if (!StringUtils.hasText(aiProvider)) {
      return "";
    }
    return aiProvider.trim().toLowerCase(Locale.ROOT);
  }

}
