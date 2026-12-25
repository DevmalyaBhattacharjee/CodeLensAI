# Module 7 — Repository embeddings

The existing Index and Re-index actions process public imports only. A disabled provider still permits source preparation and chunking for repositories without a published vector index. It never replaces an existing vector index with an unembedded snapshot. After enabling embeddings, select **Re-index** on an existing import. No background backfill runs on startup.

## Setup

Use Java 25, Maven, and the existing PostgreSQL database with pgvector installed. Verify with `SELECT extversion FROM pg_extension WHERE extname = 'vector';`. The development database was checked with pgvector 0.8.7. Spring AI model 2.0.4 is used with Spring Boot 4.1.2. The app loads `src/main/resources/embeddings.sql` after Hibernate initializes the chunk tables. The application role needs permission to create tables and indexes. No schema reset or volume change is needed.

Set variables in the backend process environment only. Keep secrets in the environment or a secret manager. Do not use NEXT_PUBLIC variables or commit credentials.

| Variable | Default | Purpose |
|---|---|---|
| EMBEDDING_PROVIDER | disabled | Exactly disabled, ollama or gemini. No fallback. |
| EMBEDDING_BATCH_SIZE | 16 | 1–64 distinct input texts per synchronous batch |
| EMBEDDING_RETRIES | 2 | 0–4 additional attempts for HTTP 429, 5xx or transport failures |
| OLLAMA_PORT | 11434 | Loopback HTTP port |
| GEMINI_EMBEDDING_MODEL | gemini-embedding-2 | Also supports gemini-embedding-001 |
| GEMINI_API_KEY | unset | Key for a dedicated, unbilled Google project |
| GEMINI_PROJECT_NUMBER | unset | Numeric project number that owns the key |
| GEMINI_KEY_ID | unset | Key resource ID, distinct from the key string |
| GEMINI_BILLING_CHECK_TOKEN | unset | Short-lived Google OAuth access token for read-only billing and key checks |
| INDEXING_CHUNK_SIZE | 800 | CL100K tokens per code chunk |
| INDEXING_CHUNK_OVERLAP | 100 | Token overlap |

### Local Ollama

Use a trusted local Ollama installation. Start Ollama if it is not running, then use PowerShell from the backend directory.

```powershell
ollama pull nomic-embed-text
ollama list
ollama show nomic-embed-text
$env:EMBEDDING_PROVIDER = "ollama"
mvn spring-boot:run
```

Only the local nomic-embed-text:latest model on 127.0.0.1 is accepted. The application checks the installed digest, embedding capability, context length and 768-dimensional output. The published [model metadata](https://ollama.com/library/nomic-embed-text/blobs/970aa74c0a90) lists 2,048 tokens. The installed model metadata is checked at runtime. Document input uses the search_document prefix and [truncation is disabled](https://docs.ollama.com/api/embed). Reduce chunk size if the provider rejects an input.

### Optional Gemini, free tier only

Leave disabled unless sending filtered public code to Google is explicitly acceptable. Free-tier requests are subject to Google's data-use terms and quotas. Review [pricing](https://ai.google.dev/gemini-api/docs/pricing) and [billing](https://ai.google.dev/gemini-api/docs/billing). Never attach a billing account or use a paid key.

1. Use a dedicated free-tier project with no billing account connected. Ensure the Gemini, Cloud Billing read and API Keys read APIs are available. If verification requires adding billing, stop and use local Ollama.
2. Set the Gemini variables above. The OAuth identity needs permission to [read project billing information](https://cloud.google.com/billing/docs/reference/rest/v1/projects/getBillingInfo) and [get the specified key string](https://docs.cloud.google.com/api-keys/docs/get-info-api-keys). Use least privilege and refresh the short-lived token in the backend environment when it expires. Never log these values.
3. Set EMBEDDING_PROVIDER to gemini and start the backend. Before submitting each batch the adapter checks billing is explicitly disabled, no billing account is attached and the configured key matches the specified project key. An unavailable verification service, missing credentials or linked billing blocks submission. These checks are point-in-time and cannot freeze external billing settings. Keep billing administratively disabled.
4. The model metadata must advertise embedContent. [Gemini Embedding 2](https://ai.google.dev/gemini-api/docs/models/gemini-embedding-2) has an 8,192-token limit and [Gemini Embedding 001](https://ai.google.dev/gemini-api/docs/models/gemini-embedding-001) has a 2,048-token limit. The adapter requests 768 dimensions. CL100K is a different tokenizer, so Gemini inputs also have a conservative UTF-8 byte cap equal to the smaller documented or runtime token limit. Some long but valid chunks can be rejected.

## Publication and operations

- Poll GET /api/repos/{id}/status as before. The embedding field contains active, processed, total, model and notice. Progress counts distinct content hashes including cached inputs. Live counters are local to the worker process.
- Each generation is scoped to repository, provider, model revision or digest, dimension and input format. embedding_vectors stores one nonzero vector(768) per repository, model identity and content hash. chunk_embeddings associates each chunk ID and commit SHA with its vector through composite foreign keys. Each identity gets a separate partial HNSW cosine index on first use. No similarity or source-reading API is exposed.
- Only complete publication sets READY, indexedAt and indexedCommitSha. The previous committed data remains visible during processing and survives failed replacement. A failed job reports FAILED with a sanitized error. Detected access loss clears sources, chunks and vectors. There is no continuous visibility monitor. Filters are heuristic.
- Provider calls are part of the atomic publication transaction and can delay writes to the same repository. The worker checks a ten-minute deadline before each generation attempt. Retries use exponential delays and respect numeric Retry-After values. Long or unrecognized delays stop processing for a later manual retry.
- Run `mvn clean compile test` against development PostgreSQL. Provider tests use mocked HTTP or model responses. The tests do not require actual keys or an Ollama installation.
