package com.prashant.springai.rag.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagUploadResponse(
  boolean success,
  String message,
  String filename,
  String type,
  Integer chunks,
  String error,
  List<String> supportedTypes
) {
  public static RagUploadResponse ok(String filename, String type, int chunks) {
    return new RagUploadResponse(true, "Document indexed successfully", filename, type, chunks, null, null);
  }

  public static RagUploadResponse unsupported(String error, List<String> supportedTypes) {
    return new RagUploadResponse(false, null, null, null, null, error, supportedTypes);
  }
}
