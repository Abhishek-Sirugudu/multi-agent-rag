package com.prashant.springai.rag.service.extractor;

import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.InvalidInputException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentContentExtractionServiceTest {

  private DocumentContentExtractionService createService() {
    return new DocumentContentExtractionService(List.of(
      new PdfContentExtractor(),
      new WordContentExtractor(),
      new TextMarkdownContentExtractor()
    ));
  }

  @Test
  void rejectsFileWhenTikaDetectedTypeDoesNotMatchExtension() {
    DocumentContentExtractionService service = createService();
    byte[] pdfMagicBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj".getBytes(StandardCharsets.US_ASCII);
    MockMultipartFile spoofedTxt = new MockMultipartFile("file", "notes.txt", "text/plain", pdfMagicBytes);

    assertThatThrownBy(() -> service.extractContent(spoofedTxt))
      .isInstanceOf(InvalidInputException.class)
      .hasMessageContaining("does not match extension");
  }

  @Test
  void rejectsEmptyTextExtractionWithBusinessValidationException() {
    DocumentContentExtractionService service = createService();
    MockMultipartFile whitespaceOnly = new MockMultipartFile(
      "file",
      "blank.txt",
      "text/plain",
      "   \n\t  ".getBytes(StandardCharsets.UTF_8)
    );

    assertThatThrownBy(() -> service.extractContent(whitespaceOnly))
      .isInstanceOf(BusinessValidationException.class)
      .hasMessageContaining("no extractable text");
  }

  @Test
  void capsExtractedTextLengthToConfiguredMaximum() {
    DocumentContentExtractionService service = createService();
    ReflectionTestUtils.setField(service, "maxExtractedChars", 10);
    MockMultipartFile file = new MockMultipartFile(
      "file",
      "policy.txt",
      "text/plain",
      "0123456789ABCDEFGHIJ".getBytes(StandardCharsets.UTF_8)
    );

    String extracted = service.extractContent(file);
    assertThat(extracted).isEqualTo("0123456789");
  }
}
