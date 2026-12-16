package com.prashant.springai.rag.controller;

import com.prashant.springai.rag.dto.RagAnswerResult;
import com.prashant.springai.rag.dto.RagDocumentSummary;
import com.prashant.springai.rag.dto.RagErrorResponse;
import com.prashant.springai.rag.dto.RagQueryRequest;
import com.prashant.springai.rag.dto.RagQueryResponse;
import com.prashant.springai.rag.dto.RagUploadResponse;
import com.prashant.springai.rag.model.RagDocumentType;
import com.prashant.springai.rag.service.ai.RAGIngesterService;
import com.prashant.springai.rag.service.ai.RAGQueryService;
import com.prashant.springai.rag.service.extractor.DocumentContentExtractionService;
import com.prashant.springai.rag.utils.AIProviderConstants;
import com.prashant.springai.rag.utils.InputSanitizer;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/rag")
@Slf4j
@AllArgsConstructor
public class RAGController {

  private final RAGIngesterService documentService;
  private final RAGQueryService ragQueryService;
  private final DocumentContentExtractionService contentExtractionService;

  @PostMapping("/upload")
  public ResponseEntity<RagUploadResponse> uploadDocument(
    @RequestParam("file") MultipartFile file,
    @RequestParam("type") RagDocumentType documentType
  ) {
    String filename = file.getOriginalFilename();
    log.info("Uploading file: {}", filename);

    List<String> pages;
    try {
      pages = contentExtractionService.extractPageContents(file);
    } catch (IllegalArgumentException e) {
      List<String> supported = Arrays.stream(contentExtractionService.supportedTypesDescription().split(","))
        .map(String::trim)
        .filter(StringUtils::hasText)
        .toList();
      return ResponseEntity.badRequest().body(RagUploadResponse.unsupported(e.getMessage(), supported));
    }

    int chunks = documentService.loadAndIndexPages(pages, filename, documentType);
    return ResponseEntity.ok(RagUploadResponse.ok(filename, documentType.name(), chunks));
  }

  @PostMapping("/query")
  public ResponseEntity<RagQueryResponse> askQuestion(
    @RequestHeader(value = AIProviderConstants.AI_PROVIDER_HEADER, required = false,
      defaultValue = AIProviderConstants.OLLAMA) String aiProvider,
    @RequestParam(value = "fileName", required = false) String fileName,
    @Valid @RequestBody RagQueryRequest request
  ) {
    String sanitizedQuestion = InputSanitizer.sanitize(request.question());
    String sanitizedFileName = StringUtils.hasText(fileName) ? InputSanitizer.sanitize(fileName) : null;
    List<String> fileNames = StringUtils.hasText(sanitizedFileName) ? List.of(sanitizedFileName) : List.of();

    RagAnswerResult result = ragQueryService.askQuestionWithSources(sanitizedQuestion, aiProvider, fileNames);
    return ResponseEntity.ok(RagQueryResponse.ok(result.answer(), sanitizedFileName, result.sources()));
  }

  @GetMapping("/documents")
  public ResponseEntity<List<RagDocumentSummary>> listDocuments() {
    return ResponseEntity.ok(documentService.listDocuments());
  }

  @DeleteMapping("/documents/{id}")
  public ResponseEntity<Void> deleteDocument(@PathVariable("id") UUID id) {
    documentService.deleteDocument(id);
    return ResponseEntity.noContent().build();
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<RagErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
    if ("type".equals(ex.getName()) && RagDocumentType.class.equals(ex.getRequiredType())) {
      return ResponseEntity.badRequest().body(new RagErrorResponse(
        false,
        "Invalid type. Use one of: POLICY, EMPLOYEE, GENERAL.",
        allowedTypeNames()
      ));
    }
    throw ex;
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  public ResponseEntity<RagErrorResponse> handleMissingType(MissingServletRequestParameterException ex) {
    if ("type".equals(ex.getParameterName())) {
      return ResponseEntity.badRequest().body(new RagErrorResponse(
        false,
        "type is required.",
        allowedTypeNames()
      ));
    }
    return ResponseEntity.badRequest().body(new RagErrorResponse(false, ex.getMessage(), null));
  }

  private List<String> allowedTypeNames() {
    return List.of(
      RagDocumentType.POLICY.name(),
      RagDocumentType.EMPLOYEE.name(),
      RagDocumentType.GENERAL.name()
    );
  }
}
