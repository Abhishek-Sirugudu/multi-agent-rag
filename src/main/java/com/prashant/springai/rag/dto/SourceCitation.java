package com.prashant.springai.rag.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SourceCitation(
  String fileName,
  String documentId,
  Double score,
  Integer pageNumber
) {
}
