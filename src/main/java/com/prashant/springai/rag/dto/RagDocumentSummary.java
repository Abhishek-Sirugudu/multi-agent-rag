package com.prashant.springai.rag.dto;

import java.time.Instant;
import java.util.UUID;

public record RagDocumentSummary(
  UUID id,
  String fileName,
  String type,
  int chunkCount,
  Instant indexedAt
) {
}
