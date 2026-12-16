package com.prashant.springai.rag.dto;

public record LlmCallResult(
  Status status,
  String content,
  String errorMessage
) {
  public enum Status {
    SUCCESS,
    EMPTY,
    TIMEOUT,
    UPSTREAM_ERROR
  }

  public boolean isSuccess() {
    return status == Status.SUCCESS;
  }

  public static LlmCallResult success(String content) {
    return new LlmCallResult(Status.SUCCESS, content, null);
  }

  public static LlmCallResult empty(String errorMessage) {
    return new LlmCallResult(Status.EMPTY, null, errorMessage);
  }

  public static LlmCallResult timeout(String errorMessage) {
    return new LlmCallResult(Status.TIMEOUT, null, errorMessage);
  }

  public static LlmCallResult upstreamError(String errorMessage) {
    return new LlmCallResult(Status.UPSTREAM_ERROR, null, errorMessage);
  }
}
