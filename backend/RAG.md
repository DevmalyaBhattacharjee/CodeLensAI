# Asking about a repository

Set environment variables on the backend process and restart it. The root `.env.example` is a reference. Spring does not automatically load it. Keep real credentials out of Git, the client, request logs and HTTP debugging. Both providers default to `disabled`. No AI credentials are required for startup.

## Provider setup

1. Choose the embedding provider used to publish the index. See [embedding setup](EMBEDDINGS.md). The provider, model version or digest, dimensions and document format must match. Re-index after changing the embedding model. Changing only the chat model does not require re-indexing.
2. Choose one chat provider below. There is no fallback. For local-only use, choose Ollama for **both** providers. Remote embedding sends the question to the embedding provider. Remote chat sends the question and filtered public repository excerpts to the chat provider. Check provider data policies first.
3. Import a public repository and run indexing with embeddings enabled. Wait for publication before asking a question.

| Provider | Backend configuration |
| --- | --- |
| Local [Ollama](https://docs.ollama.com/api/chat) | Set `EMBEDDING_PROVIDER=ollama` and `CHAT_PROVIDER=ollama`. Install and run Ollama locally with `nomic-embed-text:latest` and `llama3.2:3b` installed. Override `OLLAMA_CHAT_MODEL` and `OLLAMA_PORT` (11434) as needed. Use a local model with sufficient context and JSON support. |
| [Gemini](https://ai.google.dev/gemini-api/docs/pricing) | Set `CHAT_PROVIDER=gemini` and choose an available free Flash model via `GEMINI_CHAT_MODEL` (default `gemini-3.5-flash-lite`). For Gemini embeddings set `EMBEDDING_PROVIDER=gemini` and `GEMINI_EMBEDDING_MODEL` (default `gemini-embedding-2`). Either use requires `GEMINI_API_KEY`, `GEMINI_PROJECT_NUMBER`, `GEMINI_KEY_ID` and a current `GEMINI_BILLING_CHECK_TOKEN` with billing lookup and key-string read permission. Use a project with billing disconnected. Failed verification blocks generation. |
| [Groq](https://console.groq.com/docs/rate-limits) | Chat only. Use a dedicated free-only account. Confirm the plan, model access and absence of paid billing manually before setting `GROQ_FREE_TIER_CONFIRMED=true`, `CHAT_PROVIDER=groq` and `GROQ_API_KEY`. Select a JSON-capable `GROQ_CHAT_MODEL` (default `openai/gpt-oss-20b`). The confirmation is an operator assertion. The backend cannot verify account billing. Leave disabled if uncertain. |

## API

Send an authenticated JSON POST to `/api/repos/{id}/ask` with the imported repository UUID and existing CodeLensAI authentication.

```json
{"question":"How does this project validate incoming requests?"}
```

A successful response contains a plain-text `answer` and a `citations` array. Each citation contains `filePath`, inclusive one-based `startLine` and `endLine`, `commitSha` and `githubUrl`. No history is saved. Insufficient evidence returns HTTP 200 with a fixed explanation and empty citations. Treat answers as untrusted plain text and render links only from citations.

| HTTP | Meaning |
| --- | --- |
| 400 | Empty, over 2000 characters, sensitive or unsafe question |
| 401 / 404 | Sign-in required / no accessible public import |
| 409 | No published index, changed snapshot or incompatible embedding model |
| 429 | Rate limited. Wait before retrying. |
| 502 / 503 | Invalid provider response, upstream failure, disabled provider or unavailable configuration |

## Retrieval and safety

- `RAG_TOP_K` defaults to 8 (1-50). `RAG_SIMILARITY_THRESHOLD` defaults to 0.35 (-1 to 1). Cosine scores are scoped to the import, published commit and embedding identity.
- `RAG_CONTEXT_TOKENS` defaults to 4500 (1-32768). This estimates serialized excerpt tokens using CL100K. Allow extra model capacity for instructions, question, output and tokenizer differences. Reduce the budget for smaller models.
- Each request checks current GitHub visibility several times, including before retrieval, before sending context and before returning an answer. This consumes GitHub quota. Confirmed loss of access invokes existing cache invalidation.
- Duplicate content and overlapping lines are excluded. Suspect instructions and sensitive patterns are filtered. The model receives no tools. The server requires unique literal evidence within a supplied excerpt and constructs commit links itself. Evidence validates locations, not the correctness of every claim. Prompt and secret filters are heuristic.

Run `mvn test` in the backend with the project's PostgreSQL and pgvector test environment. Provider and GitHub calls in the RAG tests are mocked.
