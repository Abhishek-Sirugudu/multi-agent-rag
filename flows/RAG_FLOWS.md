# RAG Flows

## RAG Ingestion Flow

```mermaid
flowchart TD
    A[ADMIN uploads document POST /rag/upload] --> B[RAGController upload endpoint]
    B --> C[DocumentContentExtractionService]
    C --> D{Extension + Apache Tika MIME match}
    D -->|PDF| E[PdfContentExtractor with page metadata]
    D -->|DOC or DOCX| F[WordContentExtractor]
    D -->|TXT or MD| G[TextMarkdownContentExtractor]
    D -->|Mismatch or Unsupported| H[Return 400 Bad Request]
    E --> I[Extract and cap text content]
    F --> I
    G --> I
    I --> J{Non-empty chunks?}
    J -->|No| K[Return 422 Unprocessable Entity]
    J -->|Yes| L[RAGIngesterService transactional version-swapped indexing]
    L --> M[Add new chunks with documentId, documentVersion, allowedRoles, embeddingModel]
    M --> N[Delete old-version embeddings and upsert RagDocumentCatalog]
    N --> O[Evict RAG caches and return 200 with chunkCount]
```

## RAG Query Flow

```mermaid
flowchart TD
    A[Authenticated user asks question POST /rag/query] --> B[RAGController validates RagQueryRequest & sanitizes]
    B --> C[RAGQueryService.askQuestion]
    C --> D[Build FilterExpressionBuilder filter: fileName/documentType + allowedRoles]
    D --> E[VectorStore similarity search with threshold]
    E --> F{Relevant docs found}
    F -->|No| G[Return no information response]
    F -->|Yes| H[Build delimited context using MetadataMode.NONE]
    H --> I[Call selected chat model with prompt-injection guardrails]
    I --> J[Return generated answer + source citations]
```

## Document Management Endpoints

- `GET /rag/documents`: Lists indexed documents (`id`, `fileName`, `type`, `chunkCount`, `indexedAt`).
- `DELETE /rag/documents/{id}` (`ADMIN` only): Deletes vector chunks by `documentId`, removes catalog row, and evicts RAG caches.
