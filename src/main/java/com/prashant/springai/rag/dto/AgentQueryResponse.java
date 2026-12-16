package com.prashant.springai.rag.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentQueryResponse(
  boolean success,
  String route,
  String answer,
  String error,
  List<SourceCitation> sources
) {
  public AgentQueryResponse(boolean success, String route, String answer, String error) {
    this(success, route, answer, error, null);
  }
}
