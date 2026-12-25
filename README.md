# CodeLensAI

**Understand GitHub repositories through AI-powered conversations.**

CodeLensAI is a full-stack AI-powered code exploration platform that helps developers understand unfamiliar codebases, discover implementation details, and ask repository-specific questions using Retrieval-Augmented Generation (RAG).

## Features

- GitHub OAuth authentication with session-based security.
- Public repository discovery, import, and management.
- Asynchronous repository indexing with commit-pinned source collection.
- Token-aware code chunking with overlapping context.
- Vector embeddings and semantic search using PostgreSQL and pgvector.
- AI-powered repository conversations with source citations and GitHub permalinks.
- Persistent chat history and repository-specific chat sessions.
- Repository dashboard, indexing progress, and settings.
- Responsive interface with light and dark themes.

## Tech Stack

| Layer | Technologies |
| --- | --- |
| Frontend | Next.js, React, TypeScript, Tailwind CSS, shadcn/ui, TanStack Query |
| Backend | Java, Spring Boot, Spring Security, Spring AI, Maven |
| Database | PostgreSQL, pgvector |
| Authentication | GitHub OAuth 2.0, HTTP-only session cookies |
| Embeddings | Ollama, Gemini |
| AI generation | Gemini, Groq, Ollama |
| Infrastructure | Docker Compose |

## System Architecture

```mermaid
flowchart TD
    U[User] --> F[Next.js Frontend]
    F --> B[Spring Boot REST API]
    B --> G[GitHub API / OAuth]
    B --> D[(PostgreSQL + pgvector)]
    B --> I[Indexing Pipeline]
    I --> C[Code Chunking]
    C --> E[Embedding Provider]
    E --> D
    B --> R[RAG Pipeline]
    R --> D
    R --> L[AI Chat Provider]
    L --> R
    R --> B
```

## How It Works

1. Sign in using GitHub and import a public repository.
2. Index the repository by collecting supported source files from a specific commit.
3. Split source code into token-aware chunks and generate vector embeddings.
4. Store embeddings and source metadata in PostgreSQL with pgvector.
5. Retrieve relevant code chunks using semantic similarity when a question is submitted.
6. Generate a grounded answer using an AI model and return source-file citations.

## Project Structure

```text
CodeLensAI/
├── backend/
│   ├── src/main/java/com/codelensai/backend/
│   │   ├── config/
│   │   ├── controllers/
│   │   ├── dto/
│   │   ├── entity/
│   │   ├── exceptions/
│   │   ├── repository/
│   │   ├── security/
│   │   └── services/
│   ├── src/main/resources/
│   ├── src/test/
│   ├── EMBEDDINGS.md
│   ├── RAG.md
│   ├── REPOSITORY_IMPORTS.md
│   └── pom.xml
├── client/
│   ├── app/
│   ├── components/
│   ├── hooks/
│   ├── lib/
│   └── package.json
├── docker/
├── docker-compose.yml
├── .env.example
├── .gitignore
└── README.md
```

## Getting Started

### Prerequisites

- Java JDK compatible with `backend/pom.xml`
- Node.js compatible with the frontend dependencies
- Docker and Docker Compose
- Git
- GitHub OAuth application credentials
- Ollama and/or credentials for the selected AI providers

### 1. Clone the repository

```bash
git clone https://github.com/DevmalyaBhattacharjee/CodeLensAI.git
cd CodeLensAI
```

### 2. Configure environment variables

Create a private `.env` file in the project root using `.env.example` as a template.

```bash
cp .env.example .env
```

On Windows PowerShell:

```powershell
Copy-Item .env.example .env
```

Configure database credentials, GitHub OAuth credentials, token encryption password and salt, and the selected AI providers. Use the exact variable names in `.env.example` and the backend configuration. Never commit the actual `.env` file.

Create a GitHub OAuth application in [GitHub Developer Settings](https://github.com/settings/developers). For the default local setup:

| Setting | Value |
| --- | --- |
| Homepage URL | `http://localhost:3000` |
| Authorization callback URL | `http://localhost:8080/login/oauth2/code/github` |

### 3. Start PostgreSQL

```bash
docker compose up -d
```

The local database is configured to use PostgreSQL with pgvector. Check the configured host port in `docker-compose.yml` (the development setup uses port 5433).

### 4. Configure AI providers

For local embeddings, install [Ollama](https://ollama.com/download) and download the embedding model:

```bash
ollama pull nomic-embed-text
```

Ensure Ollama is running. The default local endpoint is `http://localhost:11434`.

For Gemini chat, obtain an API key from [Google AI Studio](https://aistudio.google.com/apikey). Configure the required provider variables and billing-verification settings documented in the backend guides. Alternatively, configure a supported local chat model or Groq according to those guides. Provider availability and usage limits may vary.

### 5. Start the backend

From the project root:

```bash
cd backend
./mvnw spring-boot:run
```

On Windows PowerShell:

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

Ensure the Spring Boot process can read the required environment variables through the configured local file import or your IDE/terminal environment. Docker Compose loading `.env` does not automatically export its values to a separately launched backend.

Backend: `http://localhost:8080`

### 6. Start the frontend

In another terminal, from the project root:

```bash
cd client
npm ci
npm run dev
```

Frontend: `http://localhost:3000`

## API Overview

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/api/auth/me` | Current authenticated user |
| POST | `/api/github/discover` | Discover GitHub profiles and repositories |
| GET | `/api/repos` | List repositories |
| POST | `/api/repos/import` | Import a public repository |
| GET | `/api/repos/{id}` | Repository details |
| DELETE | `/api/repos/{id}` | Remove repository association |
| POST | `/api/repos/{id}/refresh` | Refresh repository metadata |
| POST | `/api/repos/{id}/index` | Start indexing |
| POST | `/api/repos/{id}/reindex` | Rebuild repository index |
| GET | `/api/repos/{id}/status` | Indexing status and progress |
| POST | `/api/repos/{id}/ask` | Ask a repository-specific question |
| POST | `/api/chat/sessions` | Create a chat session |
| GET | `/api/chat/sessions` | List chat sessions |
| GET | `/api/chat/sessions/{id}` | Retrieve a chat session |
| PATCH | `/api/chat/sessions/{id}` | Rename a chat session |
| DELETE | `/api/chat/sessions/{id}` | Delete a chat session |
| POST | `/api/chat/sessions/{id}/messages` | Send a message |
| GET | `/api/chat/sessions/{id}/messages` | Retrieve chat history |

Protected endpoints require an authenticated session.

## Security

- GitHub OAuth authentication and HTTP-only session cookies.
- Encryption of stored GitHub access tokens.
- User-scoped repository and chat access controls.
- Public repository visibility checks.
- Source filtering and secret-detection heuristics.
- Commit-scoped retrieval and source citations.
- Environment-based credential configuration.

These controls reduce risk but do not guarantee detection of every secret or prompt injection. AI-generated answers should be verified against the cited source code.

## Testing

Backend (from `backend/`):

```bash
./mvnw test
```

Frontend (from `client/`):

```bash
npm run lint
npx tsc --noEmit
npm run build
```

## Additional Documentation

- [Embedding configuration](backend/EMBEDDINGS.md)
- [Retrieval-Augmented Generation](backend/RAG.md)
- [Repository discovery and imports](backend/REPOSITORY_IMPORTS.md)

## Project Status

Under active development. Live OAuth, AI provider configuration, and end-to-end indexing and chat should be verified in the target environment before production deployment.

## Author

**Devmalya Bhattacharjee**

[GitHub](https://github.com/DevmalyaBhattacharjee)
