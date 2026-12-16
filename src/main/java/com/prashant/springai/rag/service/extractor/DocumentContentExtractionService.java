package com.prashant.springai.rag.service.extractor;

import com.prashant.springai.rag.exception.BusinessValidationException;
import com.prashant.springai.rag.exception.InvalidInputException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class DocumentContentExtractionService {

  private static final Map<String, Set<String>> ALLOWED_MIME_TYPES_BY_EXTENSION = Map.of(
    "pdf", Set.of("application/pdf"),
    "docx", Set.of(
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "application/x-tika-ooxml",
      "application/zip"
    ),
    "doc", Set.of(
      "application/msword",
      "application/x-tika-msoffice"
    )
  );

  private final List<DocumentContentExtractor> extractors;
  private final Tika tika = new Tika();

  @Value("${app.rag.upload.max-extracted-chars:500000}")
  private int maxExtractedChars = 500_000;

  public String extractContent(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new BusinessValidationException("Uploaded file contains no extractable text.");
    }

    String filename = file.getOriginalFilename();
    DocumentContentExtractor extractor = extractors.stream()
      .filter(candidate -> candidate.supports(filename))
      .findFirst()
      .orElseThrow(() -> new IllegalArgumentException("Unsupported file type: " + filename));

    validateDetectedMimeType(file, filename);

    String extracted = extractor.extractContent(file);
    if (!StringUtils.hasText(extracted)) {
      throw new BusinessValidationException("Document contains no extractable text.");
    }

    if (maxExtractedChars > 0 && extracted.length() > maxExtractedChars) {
      log.warn("Extracted text for '{}' truncated from {} to {} chars.", filename, extracted.length(), maxExtractedChars);
      return extracted.substring(0, maxExtractedChars);
    }
    return extracted;
  }

  public List<String> extractPageContents(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new BusinessValidationException("Uploaded file contains no extractable text.");
    }

    String filename = file.getOriginalFilename();
    DocumentContentExtractor extractor = extractors.stream()
      .filter(candidate -> candidate.supports(filename))
      .findFirst()
      .orElseThrow(() -> new IllegalArgumentException("Unsupported file type: " + filename));

    validateDetectedMimeType(file, filename);

    if (extractor instanceof PdfContentExtractor pdfExtractor) {
      List<String> rawPages = pdfExtractor.extractPages(file);
      List<String> boundedPages = new ArrayList<>();
      int remaining = maxExtractedChars > 0 ? maxExtractedChars : Integer.MAX_VALUE;
      boolean hasText = false;
      for (String pageText : rawPages) {
        if (StringUtils.hasText(pageText)) {
          hasText = true;
        }
        if (remaining <= 0) {
          boundedPages.add("");
          continue;
        }
        if (pageText.length() > remaining) {
          boundedPages.add(pageText.substring(0, remaining));
          remaining = 0;
        } else {
          boundedPages.add(pageText);
          remaining -= pageText.length();
        }
      }
      if (!hasText) {
        throw new BusinessValidationException("Document contains no extractable text.");
      }
      return boundedPages;
    }

    return List.of(extractContent(file));
  }

  public String supportedTypesDescription() {
    return extractors.stream()
      .flatMap(extractor -> extractor.supportedExtensions().stream())
      .distinct()
      .collect(Collectors.joining(", "));
  }

  private void validateDetectedMimeType(MultipartFile file, String filename) {
    String extension = extractExtension(filename);
    String detectedMime;
    try (InputStream inputStream = file.getInputStream()) {
      detectedMime = tika.detect(inputStream);
    } catch (IOException ex) {
      throw new InvalidInputException("Unable to inspect uploaded file content: " + ex.getMessage());
    }

    if (!isMimeCompatible(extension, detectedMime)) {
      throw new InvalidInputException(
        "File content type '" + detectedMime + "' does not match extension '." + extension + "'."
      );
    }
  }

  private boolean isMimeCompatible(String extension, String detectedMime) {
    if (!StringUtils.hasText(detectedMime)) {
      return false;
    }
    String normalizedMime = detectedMime.toLowerCase(Locale.ROOT);
    if ("txt".equals(extension) || "md".equals(extension)) {
      return normalizedMime.startsWith("text/");
    }
    Set<String> allowedMimes = ALLOWED_MIME_TYPES_BY_EXTENSION.get(extension);
    return allowedMimes != null && allowedMimes.contains(normalizedMime);
  }

  private String extractExtension(String filename) {
    if (!StringUtils.hasText(filename)) {
      return "";
    }
    int lastDot = filename.lastIndexOf('.');
    if (lastDot < 0 || lastDot == filename.length() - 1) {
      return "";
    }
    return filename.substring(lastDot + 1).trim().toLowerCase(Locale.ROOT);
  }
}
