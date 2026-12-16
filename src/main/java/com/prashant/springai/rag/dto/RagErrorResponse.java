package com.prashant.springai.rag.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagErrorResponse(
  boolean success,
  String error,
  List<String> allowedTypes
) {
}
