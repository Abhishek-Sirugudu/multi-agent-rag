package com.prashant.springai.rag.dto;

import java.util.List;

public record RagAnswerResult(
  String answer,
  List<SourceCitation> sources
) {
}
