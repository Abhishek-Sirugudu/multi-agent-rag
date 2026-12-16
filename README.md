# Multi-Agent RAG Support Assistant (Spring AI)

A stateless, REST-only agentic support backend built with **Java 21**, **Spring Boot 3.5.16**, and **Spring AI 1.1.2**. It classifies incoming questions into one of four routes (`RAG`, `TOOLS`, `COMBINED`, `GENERAL`) and dispatches them across a PostgreSQL + `pgvector` knowledge base, an ownership-checked order lookup tool, and configurable LLM providers (`openai`, `gemini`, `groq`, `ollama`, or via `litellm`).

## Features

- **Intent & Route Classification**: LLM-based structured classification with word-boundary keyword fallback (`AgentClassificationService`). Only LLM-produced classifications are cached.
- **Strategy-Pattern Routing**: `AgentRouteHandler` implementations for `RAG`, `TOOLS`, `COMBINED`, and `GENERAL` (`GeneralRouteHandler` uses a dedicated general-purpose `ChatClient` and honors `ai-provider`).
- **Transactional RAG Ingestion & Management**:
  - Supports `.pdf` (Apache PDFBox with page metadata), `.doc`/`.docx` (Apache POI), `.txt`, and `.md`, verified by Apache Tika MIME detection.
  - Version-swapped transactional indexing (`documentId`, `documentVersion`, `embeddingModel`, `allowedRoles`) so failed embeddings never wipe previously indexed chunks.
  - Endpoints to list (`GET /rag/documents`) and delete (`DELETE /rag/documents/{id}`) indexed documents.
- **Role-Filtered Retrieval & Citations**:
  - Builds metadata filters with `FilterExpressionBuilder` (`documentType` / `fileName` + `allowedRoles`), preventing `USER` callers from retrieving `EMPLOYEE` handbook chunks.
  - Returns `sources` (`fileName`, `documentId`, `score`) on `/rag/query` and `/agent/query`.
- **Order Tracking & Admin Lifecycle**:
  - Read-only `getOrderByNumber` LLM `@Tool` scoped to the authenticated principal's `customerId` (or all orders for `ADMIN`), returning a coarse order summary without customer PII.
  - `GET /order-tracking` and `POST /order-tracking`.
  - Admin-only REST endpoints: `POST /orders/{orderNumber}/cancel` and `PUT /orders/{orderNumber}/delivery` with `@Version` optimistic locking and cache eviction.
- **Security, Rate Limiting & Guardrails**:
  - Stateless `X-API-Key` authentication using SHA-256 key hashes mapped to roles (`ADMIN`, `USER`, `EMPLOYEE`) and optional `customerId`.
  - Per-API-key Bucket4j rate limiting (`429 Too Many Requests`).
  - Case-insensitive configurable input blocklist, delimited prompts, and PII/secret output filtering.
- **Observability & Migrations**:
  - Flyway versioned PostgreSQL migrations (`V1`–`V4`).
  - Spring Boot Actuator (`/actuator/health`, `/actuator/info`, `/actuator/prometheus`), correlation IDs (`X-Correlation-Id`), and RFC 9457 `ProblemDetail` error responses.

## Architecture

```mermaid
flowchart LR
    Client["Client (REST / X-API-Key)"] --> Filters["CorrelationId + API-Key Auth + Bucket4j Rate Limit"]
    Filters --> Controllers["AgentController / RAGController / LLMOrderTrackingController / OrderController"]
    Controllers --> Orchestrator["AgentOrchestratorService"]
    Orchestrator --> Classifier["AgentClassificationService (LLM + Heuristic Fallback)"]
    Classifier -->|RAG| Rag["RagRouteHandler -> RAGQueryService"]
    Classifier -->|TOOLS| Tools["ToolsRouteHandler -> LLMOrderTrackingService (@Tool)"]
    Classifier -->|COMBINED| Combined["CombinedRouteHandler -> OrderService + RAGQueryService"]
    Classifier -->|GENERAL| General["GeneralRouteHandler -> General ChatClient"]
    Rag --> PgVector[("PostgreSQL + pgvector")]
    Tools --> Postgres[("PostgreSQL (orders)")]
    Combined --> PgVector
    Combined --> Postgres
```

## Authentication Setup

All endpoints except `/actuator/health` require an `X-API-Key` header. Keys are configured as **SHA-256 hex hashes** under `app.security.api-keys` in `application.yml` (never plaintext):

- **ADMIN** (`ADMIN`, `EMPLOYEE`, `USER`): full access including `/rag/upload`, `DELETE /rag/documents/{id}`, and `/orders/**`.
- **EMPLOYEE** (`EMPLOYEE`, `USER`): can query `POLICY`, `GENERAL`, and `EMPLOYEE` documents.
- **USER** (`USER`, optional `customerId`): can query `POLICY` and `GENERAL` documents and only their own orders.

Note: The API is **stateless**; multi-turn server-side chat memory is not enabled.

## Configuration & Environment Variables

| Variable / Property | Default | Description |
|---|---|---|
| `OPEN_API_KEY` | *(required)* | OpenAI API key (also used for `text-embedding-3-small` embeddings) |
| `GEMINI_API_KEY` | `""` | Optional Gemini OpenAI-compatible API key |
| `GROQ_API_KEY` | `""` | Optional Groq OpenAI-compatible API key |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Ollama base URL |
| `LITELLM_BASE_URL` | `http://localhost:4000` | LiteLLM proxy base URL (`litellm` profile) |
| `LITELLM_MASTER_KEY` | *(required in `litellm`)* | LiteLLM master key |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/ai_ecommerce` | PostgreSQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | PostgreSQL username |
| `DB_PASSWORD` | `""` | PostgreSQL password |
| `APP_RAG_SIMILARITY_THRESHOLD` | `0.60` | Minimum cosine similarity threshold for vector retrieval |
| `APP_RAG_EMBEDDING_DIMENSION` | `1536` | Vector dimension (must match `vector_store` schema) |
| `APP_AI_LLM_TIMEOUT_SECONDS` | `120` | Bounded executor timeout for LLM calls |
| `APP_SECURITY_API_KEYS` | *(configured in `application.yml`)* | List of SHA-256 hashed API keys, roles, and `customerId` |
| `APP_RATE_LIMIT_REQUESTS_PER_MINUTE` | `60` | Per-API-key request limit per minute |

> **Switching Embeddings**: OpenAI `text-embedding-3-small` (1536 dimensions) is the default. To use an OpenAI-compatible local embedding endpoint, set `spring.ai.openai.embedding.base-url` and update the model/dimension property; changing embedding models requires a Flyway migration for `vector(N)` and full re-indexing of all documents.

## Local & Docker Setup

1. Copy `.env.example` to `.env` and fill in your keys:
   ```bash
   cp .env.example .env
   ```
2. Start PostgreSQL (`pgvector/pgvector:pg16`) and LiteLLM:
   ```bash
   docker compose --env-file .env up -d litellm postgres-pgvector
   ```
3. Run the application (add `-Dspring-boot.run.profiles=dev` to seed sample orders `ORD-0001`..`ORD-0003`):
   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```
4. Or run the containerized app service via Compose profile:
   ```bash
   docker compose --env-file .env --profile app up -d --build
   ```

## API Summary

| Method & Path | Role | Purpose |
|---|---|---|
| `GET /actuator/health` | Public | Liveness/readiness health check |
| `POST /agent/query` | Authenticated | Unified agent (`RAG`, `TOOLS`, `COMBINED`, `GENERAL`) |
| `POST /rag/upload` | `ADMIN` | Upload & index PDF/DOC/DOCX/TXT/MD (`POLICY`, `EMPLOYEE`, `GENERAL`) |
| `GET /rag/documents` | Authenticated | List indexed documents |
| `DELETE /rag/documents/{id}` | `ADMIN` | Delete document chunks and catalog entry |
| `POST /rag/query` | Authenticated | Direct RAG Q&A with optional `fileName` filter |
| `GET` / `POST /order-tracking` | Authenticated | Natural-language order lookup via `@Tool` |
| `POST /orders/{orderNumber}/cancel` | `ADMIN` | Cancel an order (`SHIPPED`/`DELIVERED` rejected) |
| `PUT /orders/{orderNumber}/delivery` | `ADMIN` | Update order delivery info |

Example `POST /agent/query`:
```bash
curl -X POST http://localhost:8080/agent/query \
  -H "Content-Type: application/json" \
  -H "X-API-Key: <your-api-key>" \
  -H "ai-provider: openai" \
  -d '{"query": "What is the return policy for electronics?"}'
```

## Running Tests & Coverage

Run the full verification suite (unit tests, `@WebMvcTest`, security tests, Testcontainers `pgvector` integration tests, and JaCoCo coverage check):
```bash
./mvnw -B verify
```
To run all tests that do not require a local PostgreSQL or Docker daemon:
```bash
./mvnw -q test "-Dtest=!SpringAIRAGApplicationTests"
```
A Postman collection is available at `postman/Spring ai Rag.postman_collection.json`, and architecture diagrams live in `flows/*.md`.

## Known Limitations

- **Synchronous ingestion**: `POST /rag/upload` extracts, chunks, and embeds synchronously within the HTTP request.
- **In-process caching**: Caffeine caches (`intentClassificationCache`, `orderReadCache`, `orderLlmResponseCache`, `ragQueryResponseCache`, `ragContextCache`) and Bucket4j buckets are per-instance; multi-instance deployments would need Redis.
- **No streaming**: Responses are returned as complete JSON payloads (no SSE streaming).
- **Basic vector retrieval**: Uses cosine similarity without hybrid full-text search or a cross-encoder reranker.
- **Stateless API**: Multi-turn conversation memory is not supported.

## Acknowledgements

This project started from the **HungryCoders** Spring AI RAG course and was refactored and hardened into a multi-agent RAG reference implementation.
