package com.prashant.springai.rag.exception;

public class LlmUpstreamException extends RuntimeException {
  public LlmUpstreamException(String message, Throwable cause) {
    super(message, cause);
  }
}
