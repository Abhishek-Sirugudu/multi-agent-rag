package com.prashant.springai.rag.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagQueryResponse(
  boolean success,
  String answer,
  String fileName,
  String error
) {
  public static RagQueryResponse ok(String answer, String fileName) {
    return new RagQueryResponse(true, answer, fileName, null);
  }
}
