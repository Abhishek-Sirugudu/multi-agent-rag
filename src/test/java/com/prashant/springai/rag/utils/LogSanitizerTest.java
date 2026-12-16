package com.prashant.springai.rag.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogSanitizerTest {

  @Test
  void summarizeExcludesRawTextAndReportsLengthAndShortHash() {
    String question = "My order ORD-0001 for Alice Johnson is delayed";
    String summary = LogSanitizer.summarize(question);

    assertThat(summary).startsWith("len=" + question.length() + ",hash=");
    assertThat(summary).doesNotContain("Alice").doesNotContain("ORD-0001");
    assertThat(summary).isEqualTo(LogSanitizer.summarize(question));
  }

  @Test
  void hashKeyExcludesRawQuestionText() {
    String key = "ollama|NONE|v1|what is my secret order?";
    String hashed = LogSanitizer.hashKey(key);

    assertThat(hashed).startsWith("sha256:");
    assertThat(hashed).hasSize("sha256:".length() + 12);
    assertThat(hashed).doesNotContain("secret").doesNotContain("ollama");
  }
}
