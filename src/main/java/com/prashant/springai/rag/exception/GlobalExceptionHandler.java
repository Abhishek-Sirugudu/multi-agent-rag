package com.prashant.springai.rag.exception;

import com.prashant.springai.rag.config.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  @ExceptionHandler({CompletionException.class, ExecutionException.class})
  public ResponseEntity<Object> handleAsyncWrapperException(Exception ex, HttpServletRequest request) {
    Throwable cause = unwrapAsyncException(ex);
    if (cause instanceof NonTransientAiException aiEx) {
      return handleNonTransientAi(aiEx, request);
    }
    if (cause instanceof LlmTimeoutException timeoutEx) {
      return handleLlmTimeout(timeoutEx, request);
    }
    if (cause instanceof LlmUpstreamException upstreamEx) {
      return handleLlmUpstream(upstreamEx, request);
    }
    if (cause instanceof InvalidInputException invalidEx) {
      return handleInvalidInput(invalidEx, request);
    }
    if (cause instanceof ResourceNotFoundException notFoundEx) {
      return handleResourceNotFound(notFoundEx, request);
    }
    if (cause instanceof BusinessValidationException bizEx) {
      return handleBusinessValidation(bizEx, request);
    }
    return handleUnhandled(cause instanceof Exception c ? c : ex, request);
  }

  @ExceptionHandler(NonTransientAiException.class)
  public ResponseEntity<Object> handleNonTransientAi(
    NonTransientAiException ex,
    HttpServletRequest request
  ) {
    if (isGuardrailBlockedError(ex)) {
      log.warn("Guardrail blocked request for path {}", request.getRequestURI(), ex);
      return buildProblemResponse(
        HttpStatus.FORBIDDEN,
        "GUARDRAIL_BLOCKED",
        "Your request was blocked by safety guardrails. Please rephrase and avoid sensitive personal data.",
        request
      );
    }

    log.error("Non-transient AI exception for path {}", request.getRequestURI(), ex);
    return buildProblemResponse(
      HttpStatus.BAD_GATEWAY,
      "AI_UPSTREAM_ERROR",
      "AI provider request failed. Please retry in a moment.",
      request
    );
  }

  @ExceptionHandler(LlmTimeoutException.class)
  public ResponseEntity<Object> handleLlmTimeout(LlmTimeoutException ex, HttpServletRequest request) {
    log.error("LLM timeout for path {}: {}", request.getRequestURI(), ex.getMessage());
    return buildProblemResponse(
      HttpStatus.GATEWAY_TIMEOUT,
      "LLM_TIMEOUT",
      ex.getMessage(),
      request
    );
  }

  @ExceptionHandler(LlmUpstreamException.class)
  public ResponseEntity<Object> handleLlmUpstream(LlmUpstreamException ex, HttpServletRequest request) {
    log.error("LLM upstream failure for path {}: {}", request.getRequestURI(), ex.getMessage());
    return buildProblemResponse(
      HttpStatus.BAD_GATEWAY,
      "AI_UPSTREAM_ERROR",
      ex.getMessage(),
      request
    );
  }

  @ExceptionHandler(InvalidInputException.class)
  public ResponseEntity<Object> handleInvalidInput(InvalidInputException ex, HttpServletRequest request) {
    return buildProblemResponse(HttpStatus.BAD_REQUEST, "INVALID_INPUT", ex.getMessage(), request);
  }

  @ExceptionHandler(ResourceNotFoundException.class)
  public ResponseEntity<Object> handleResourceNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
    return buildProblemResponse(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", ex.getMessage(), request);
  }

  @ExceptionHandler(BusinessValidationException.class)
  public ResponseEntity<Object> handleBusinessValidation(BusinessValidationException ex, HttpServletRequest request) {
    return buildProblemResponse(HttpStatus.UNPROCESSABLE_ENTITY, "BUSINESS_VALIDATION_ERROR", ex.getMessage(), request);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<Object> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
    String message = "Invalid value for parameter '" + ex.getName() + "'.";
    return buildProblemResponse(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message, request);
  }

  @Override
  protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
    MaxUploadSizeExceededException ex,
    HttpHeaders headers,
    HttpStatusCode status,
    WebRequest request
  ) {
    ProblemDetail problem = createProblemDetail(
      ex,
      HttpStatus.PAYLOAD_TOO_LARGE,
      "Uploaded file exceeds the maximum allowed size.",
      null,
      null,
      request
    );
    enrichProblemDetail(problem, "PAYLOAD_TOO_LARGE", extractPath(request));
    return handleExceptionInternal(ex, problem, headers, HttpStatus.PAYLOAD_TOO_LARGE, request);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Object> handleUnhandled(Exception ex, HttpServletRequest request) {
    log.error("Unhandled exception for path {}", request.getRequestURI(), ex);
    return buildProblemResponse(
      HttpStatus.INTERNAL_SERVER_ERROR,
      "INTERNAL_SERVER_ERROR",
      "Something went wrong while processing your request. Please try again.",
      request
    );
  }

  private ResponseEntity<Object> buildProblemResponse(
    HttpStatus status,
    String code,
    String detail,
    HttpServletRequest request
  ) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(status.getReasonPhrase());
    enrichProblemDetail(problem, code, request.getRequestURI());
    return ResponseEntity.status(status).body(problem);
  }

  private void enrichProblemDetail(ProblemDetail problem, String code, String path) {
    problem.setProperty("code", code);
    problem.setProperty("timestamp", Instant.now().toString());
    String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
    if (StringUtils.hasText(correlationId)) {
      problem.setProperty("correlationId", correlationId);
    }
    if (StringUtils.hasText(path)) {
      problem.setInstance(URI.create(path));
    }
  }

  private String extractPath(WebRequest request) {
    if (request instanceof ServletWebRequest servletWebRequest) {
      return servletWebRequest.getRequest().getRequestURI();
    }
    return null;
  }

  private Throwable unwrapAsyncException(Throwable throwable) {
    Throwable current = throwable;
    while ((current instanceof CompletionException || current instanceof ExecutionException)
      && current.getCause() != null) {
      current = current.getCause();
    }
    return current;
  }

  private boolean isGuardrailBlockedError(Throwable throwable) {
    Throwable current = throwable;
    while (current != null) {
      if (containsGuardrailBlockMarkers(current.getMessage())) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private boolean containsGuardrailBlockMarkers(String message) {
    if (!StringUtils.hasText(message)) {
      return false;
    }
    String normalized = message.toLowerCase(Locale.ROOT);
    return normalized.contains("content blocked")
      || normalized.contains("pattern detected")
      || normalized.contains("\"code\":\"403\"");
  }
}
