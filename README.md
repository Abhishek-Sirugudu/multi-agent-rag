# Multi-Agent RAG Support Backend

A stateless, production-hardened **Spring Boot + Spring AI** REST backend for e-commerce customer support and internal policy Q&A. It classifies incoming queries across four execution routes (`RAG`, `TOOLS`, `COMBINED`, `GENERAL`) and orchestrates a PostgreSQL/`pgvector` knowledge base, ownership-scoped order lookup tools, and multi-provider LLMs (`openai`, `gemini`, `groq`, `ollama`, or `litellm`).

---

## Key Features

- **Intent & Route Classification:** Classifies queries via structured LLM output with a word-boundary keyword fallback (`AgentClassificationService`); caches only LLM-produced classifications in Caffeine.
- **Strategy-Pattern Route Dispatching:** `AgentRouteHandler` implementations for `RAG`, `TOOLS`, `COMBINED`, and `GENERAL`, honoring the per-request `ai-provider` header.
- **Transactional RAG Ingestion & Management:** Extracts `.pdf` (with page metadata), `.doc`/`.docx`, `.txt`, and `.md` files with Apache Tika MIME verification, performs version-swapped transactional indexing (`documentId`, `documentVersion`, `embeddingModel`, `allowedRoles`), and exposes `GET /rag/documents` and `DELETE /rag/documents/{id}`.
- **Role-Filtered Vector Retrieval & Citations:** Builds metadata filters via `FilterExpressionBuilder` (`documentType`/`fileName` + `allowedRoles`), preventing `USER` callers from accessing `EMPLOYEE` documents, and returns `sources` (`fileName`, `documentId`, `score`).
- **Ownership-Scoped Order Tracking & Lifecycle:** Read-only `getOrderByNumber` `@Tool` scoped to the authenticated principal's `customerId` (or all orders for `ADMIN`), plus `ADMIN`-only `POST /orders/{orderNumber}/cancel` and `PUT /orders/{orderNumber}/delivery` with `@Version` optimistic locking.
- **Security, Rate Limiting & Guardrails:** Stateless `X-API-Key` authentication using SHA-256 key hashes (`ADMIN`, `EMPLOYEE`, `USER`), per-key Bucket4j rate limiting (`429`), case-insensitive configurable input blocklists, delimited prompts, and PII/secret output filtering.
- **Observability & Schema Migrations:** Flyway migrations (`V1`–`V5`), Actuator (`/actuator/health`, `/actuator/info`, `/actuator/prometheus`), correlation IDs (`X-Correlation-Id`), and RFC 9457 `ProblemDetail` error responses.

---

## System Architecture & End-to-End Flow

### High-Level Architecture

```mermaid
flowchart TD
    Client["REST Client (X-API-Key, ai-provider)"] --> Filters["CorrelationId + ApiKeyAuth + Bucket4j Rate Limit"]
    Filters --> Controllers["Controllers (Agent, RAG, OrderTracking, Order)"]
    Controllers --> Orchestrator["AgentOrchestratorService"]
    Orchestrator --> Classifier["AgentClassificationService"]
    Classifier -->|RAG| RagHandler["RagRouteHandler -> RAGQueryService"]
    Classifier -->|TOOLS| ToolsHandler["ToolsRouteHandler -> LLMOrderTrackingService"]
    Classifier -->|COMBINED| CombinedHandler["CombinedRouteHandler -> OrderService + RAGQueryService"]
    Classifier -->|GENERAL| GeneralHandler["GeneralRouteHandler -> General ChatClient"]
    RagHandler --> PgVector[("PostgreSQL + pgvector")]
    CombinedHandler --> PgVector
    ToolsHandler --> Postgres[("PostgreSQL (orders)")]
    CombinedHandler --> Postgres
    RagHandler --> Providers["LLM Providers (OpenAI / Gemini / Groq / Ollama / LiteLLM)"]
    ToolsHandler --> Providers
    CombinedHandler --> Providers
    GeneralHandler --> Providers
```

### Query & Ingestion Data Flow

```mermaid
flowchart TD
    Q["POST /agent/query"] --> Sanitize["Validate & Sanitize Input"]
    Sanitize --> Extract["Extract Order Number (ORD-\\d{4,})"]
    Extract --> Classify["Classify Route & Intent"]
    Classify -->|RAG / COMBINED| Filter["Build FilterExpressionBuilder (scope + allowedRoles)"]
    Filter --> Search["pgvector Cosine Search (threshold >= 0.60)"]
    Search --> Prompt["Delimited Prompt + MetadataMode.NONE"]
    Prompt --> LLM["Bounded Executor + Timeout + Retry"]
    LLM --> Out["Output PII/Secret Guardrail -> AgentQueryResponse (+ sources)"]

    U["POST /rag/upload (ADMIN)"] --> Tika["Extension + Apache Tika MIME Check"]
    Tika --> Split["TokenTextSplitter"]
    Split --> Embed["Embed & Add Versioned Chunks"]
    Embed --> Swap["@Transactional: Delete Old Chunks + Upsert Catalog + Evict Cache"]
```

---

## Tech Stack

| Layer | Technologies |
|---|---|
| **Language & Framework** | Java 21, Spring Boot 3.5.16, Spring Web, Spring Security, Spring Validation |
| **AI & Vector Store** | Spring AI 1.1.2 (`spring-ai-starter-model-openai`, `spring-ai-starter-vector-store-pgvector`) |
| **Database & Migrations** | PostgreSQL 16 (`pgvector/pgvector:pg16`), Spring Data JPA, Flyway |
| **Document Parsing** | Apache PDFBox 3.0.8, Apache POI 5.4.1, Apache Tika 3.1.0 |
| **Caching & Rate Limiting** | Caffeine (in-process TTL caches), Bucket4j 8.23.0 |
| **Observability & Mapping** | Spring Boot Actuator, Micrometer Prometheus, MapStruct 1.6.3, Lombok |
| **Gateway & DevOps** | LiteLLM Proxy, Docker Compose, GitHub Actions, JaCoCo 0.8.12, Trivy |

---

## Project Structure

```text
.
├── .github/workflows/ci.yml       # CI build, pgvector tests, JaCoCo, Trivy
├── docker/postgres-init/          # Postgres init script for LiteLLM DB
├── flows/                         # Mermaid flow docs and PNG diagrams
├── postman/                       # Postman collection with env variables
├── src/main/java/com/prashant/springai/rag/
│   ├── config/                    # Security, models, caching, tools, routing
│   ├── controller/                # REST endpoints and request validation
│   ├── dto/                       # Java record request/response DTOs
│   ├── exception/                 # RFC 9457 ProblemDetail exception handler
│   ├── mapper/                    # MapStruct entity-to-DTO mappers
│   ├── model/                     # JPA entities (Order, RagDocumentCatalog)
│   ├── repository/                # Spring Data JPA repositories
│   ├── security/                  # API-key auth filter and Bucket4j limiter
│   ├── service/                   # OrderService, RAG, classification, extractors
│   └── utils/                     # InputSanitizer and heuristic resolvers
├── src/main/resources/
│   ├── db/migration/              # Flyway SQL migrations (V1–V5)
│   ├── docs/                      # Sample policy and handbook documents
│   ├── prompts/                   # System and user prompt templates
│   ├── application.yml            # Core Spring AI, RAG, cache, security config
│   ├── application.properties     # Datasource, pgvector, Flyway settings
│   └── application-litellm.yml    # LiteLLM proxy profile overrides
├── Dockerfile                     # Multi-stage non-root JRE 21 image
├── docker-compose.yml             # Postgres, LiteLLM, and optional app service
├── litellm-config.yaml            # LiteLLM model aliases and guardrails
└── pom.xml                        # Maven build, dependencies, JaCoCo rules
```

---

## Getting Started (Local Setup)

### Prerequisites
- **Java 21** (JDK 21)
- **Docker & Docker Compose** (for PostgreSQL + `pgvector` and optional LiteLLM proxy)
- **Maven** (included via `./mvnw` / `mvnw.cmd`)

### 1. Clone and Configure Environment
```bash
git clone https://github.com/Abhishek-Sirugudu/multi-agent-rag.git
cd multi-agent-rag
cp .env.example .env
```
Edit `.env` and supply at least `OPEN_API_KEY` (used for embeddings and OpenAI chat) and database credentials.

### 2. Start Infrastructure
```bash
docker compose --env-file .env up -d litellm postgres-pgvector
```

### 3. Run the Application
Run with the `dev` profile if you want sample orders (`ORD-0001`–`ORD-0003`) seeded on an empty database:
```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```
To route all chat and embedding traffic through LiteLLM, activate the `litellm` profile:
```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,litellm
```
Or run the containerized app service via Docker Compose:
```bash
docker compose --env-file .env --profile app up -d --build
```

### 4. Run Tests
```bash
# Full suite (requires Docker/Postgres for SpringAIRAGApplicationTests & Testcontainers)
./mvnw -B verify

# Unit & WebMvc tests without a local database
./mvnw -q test "-Dtest=!SpringAIRAGApplicationTests"
```

### Environment Variables

| Variable | Description | Required? | Example |
|---|---|---|---|
| `OPEN_API_KEY` | OpenAI API key (chat + `text-embedding-3-small`) | Yes | `sk-proj-...` |
| `GEMINI_API_KEY` | Gemini OpenAI-compatible API key | No | `AIza...` |
| `GROQ_API_KEY` | Groq OpenAI-compatible API key | No | `gsk_...` |
| `OLLAMA_API_KEY` | Ollama API key if proxy requires one | No | `""` |
| `OLLAMA_BASE_URL` | Ollama endpoint for Compose/LiteLLM | No | `http://host.docker.internal:11434` |
| `LITELLM_MASTER_KEY` | LiteLLM proxy key (`litellm` profile & Compose) | In `litellm` | `sk-litellm-local-dev-change-me` |
| `LITELLM_BASE_URL` | LiteLLM proxy base URL | No | `http://localhost:4000` |
| `SPRING_DATASOURCE_URL` | PostgreSQL JDBC URL | No (has default) | `jdbc:postgresql://localhost:5432/ai_ecommerce` |
| `SPRING_DATASOURCE_USERNAME` | PostgreSQL username for Spring | No (has default) | `app_user` |
| `DB_PASSWORD` | PostgreSQL password for Spring | Yes (for live DB) | `app_db_local_dev_change_me` |
| `POSTGRES_DB` | Postgres database name (Compose) | In Compose | `postgres` |
| `POSTGRES_USER` | Postgres admin user (Compose) | In Compose | `postgres` |
| `POSTGRES_PASSWORD` | Postgres admin password (Compose) | In Compose | `postgres_local_dev_change_me` |
| `DATABASE_URL` | Prisma/Postgres URL for LiteLLM (Compose) | In Compose | `postgresql://app_user:pass@postgres-pgvector:5432/litellm` |
| `PGVECTOR_DIMENSIONS` | Embedding vector dimensions (`vector_store`) | No (default `1536`) | `1536` |
| `APP_AI_GENERAL_PROVIDER` | Default provider for `GENERAL` route | No | `ollama` |
| `APP_SECURITY_API_KEY_HEADER` | HTTP header name for API key auth | No (default `X-API-Key`) | `X-API-Key` |
| `APP_SECURITY_RATE_LIMIT_RPM` | Per-key requests per minute | No (default `60`) | `60` |
| `APP_SECURITY_RATE_LIMIT_BURST` | Per-key token bucket burst capacity | No (default `20`) | `20` |

> **API Keys Configuration:** Configure `app.security.keys` in `application.yml` (or env/profile overrides) with SHA-256 hex hashes of your API keys, mapped to `roles` (`ADMIN`, `EMPLOYEE`, `USER`) and an optional `customerId`.

---

## API Endpoints

All endpoints except `/actuator/health` require the `X-API-Key` header.

| Method | Route | Role / Access | Purpose |
|---|---|---|---|
| `GET` | `/actuator/health` | Public | Application health and readiness |
| `POST` | `/agent/query` | Authenticated | Unified multi-agent query (`RAG`, `TOOLS`, `COMBINED`, `GENERAL`) |
| `POST` | `/rag/upload` | `ADMIN` | Upload & index PDF, DOC, DOCX, TXT, or MD (`POLICY`, `EMPLOYEE`, `GENERAL`) |
| `GET` | `/rag/documents` | Authenticated | List indexed documents and chunk counts |
| `DELETE` | `/rag/documents/{id}` | `ADMIN` | Delete vector chunks and catalog entry by document ID |
| `POST` | `/rag/query` | Authenticated | Direct RAG Q&A with optional `fileName` query param |
| `GET` / `POST` | `/order-tracking` | Authenticated | Natural-language order lookup scoped to principal `customerId` |
| `POST` | `/orders/{orderNumber}/cancel` | `ADMIN` | Cancel an order (rejects `SHIPPED`/`DELIVERED`) |
| `PUT` | `/orders/{orderNumber}/delivery` | `ADMIN` | Update order delivery details |

### Quick Usage Example

```bash
curl -X POST http://localhost:8080/agent/query \
  -H "Content-Type: application/json" \
  -H "X-API-Key: <your-api-key>" \
  -H "ai-provider: openai" \
  -d '{"query": "What is the return policy for electronic items?"}'
```

---

## Acknowledgements

This project originated from the **HungryCoders** Spring AI RAG course and was refactored and hardened into a multi-agent RAG backend.
