package com.prashant.springai.rag.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagQueryResponse(
  boolean success,
  String answer,
  String fileName,
  String error,
  List<SourceCitation> sources
) {
  public static RagQueryResponse ok(String answer, String fileName) {
    return new RagQueryResponse(true, answer, fileName, null, null);
  }

  public static RagQueryResponse ok(String answer, String fileName, List<SourceCitation> sources) {
    return new RagQueryResponse(true, answer, fileName, null, sources);
  }
}
