package com.prashant.springai.rag.service.extractor;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExtractorsUnitTest {

  @Test
  void textMarkdownExtractorSupportsTxtAndMd() {
    TextMarkdownContentExtractor extractor = new TextMarkdownContentExtractor();
    assertThat(extractor.supports("notes.txt")).isTrue();
    assertThat(extractor.supports("README.MD")).isTrue();
    assertThat(extractor.supports("doc.pdf")).isFalse();

    MockMultipartFile file = new MockMultipartFile("file", "notes.md", "text/markdown", "# Heading".getBytes(StandardCharsets.UTF_8));
    assertThat(extractor.extractContent(file)).isEqualTo("# Heading");
  }

  @Test
  void pdfExtractorExtractsPagesSeparately() throws Exception {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (PDDocument doc = new PDDocument()) {
      for (String text : List.of("Page One Content", "Page Two Content")) {
        PDPage page = new PDPage();
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
          cs.beginText();
          cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
          cs.newLineAtOffset(50, 700);
          cs.showText(text);
          cs.endText();
        }
      }
      doc.save(baos);
    }

    PdfContentExtractor extractor = new PdfContentExtractor();
    MockMultipartFile pdf = new MockMultipartFile("file", "sample.pdf", "application/pdf", baos.toByteArray());
    List<String> pages = extractor.extractPages(pdf);

    assertThat(pages).hasSize(2);
    assertThat(pages.get(0)).contains("Page One Content");
    assertThat(pages.get(1)).contains("Page Two Content");
  }

  @Test
  void wordExtractorExtractsDocxParagraphs() throws Exception {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (XWPFDocument doc = new XWPFDocument()) {
      XWPFParagraph p = doc.createParagraph();
      p.createRun().setText("Employee Leave Policy");
      doc.write(baos);
    }

    WordContentExtractor extractor = new WordContentExtractor();
    assertThat(extractor.supports("policy.docx")).isTrue();
    assertThat(extractor.supports("legacy.doc")).isTrue();
    MockMultipartFile docx = new MockMultipartFile(
      "file",
      "policy.docx",
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      baos.toByteArray()
    );
    assertThat(extractor.extractContent(docx)).contains("Employee Leave Policy");
  }
}
