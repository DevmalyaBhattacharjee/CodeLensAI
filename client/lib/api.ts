export type IndexStatus = "NOT_INDEXED" | "PENDING" | "INDEXING" | "READY" | "FAILED";

export type User = {
  id: string;
  githubId: number;
  githubUsername: string;
  displayName: string;
  avatarUrl: string | null;
};

export type EmbeddingProgress = {
  active: boolean;
  processed: number;
  total: number;
  model: string | null;
  notice: string | null;
};

export type ChunkProgress = {
  filesProcessed: number;
  filesTotal: number;
  chunksCreated: number;
};

export type Repository = {
  id: string;
  githubRepoId: number;
  owner: string;
  name: string;
  fullName: string;
  isPrivate: boolean;
  importedAt: string | null;
  createdAt: string;
  updatedAt: string;
  githubUpdatedAt: string | null;
  ownerAvatarUrl: string | null;
  stars: number | null;
  forks: number | null;
  size: number | null;
  visibility: string;
  archived: boolean | null;
  indexedCommitSha: string | null;
  unavailable: boolean;
  defaultBranch: string;
  language: string | null;
  htmlUrl: string | null;
  description: string | null;
  indexStatus: IndexStatus;
  indexedAt: string | null;
  chunkCount: number;
  chunking: ChunkProgress | null;
  embedding: EmbeddingProgress | null;
  filesTotal: number;
  filesProcessed: number;
  sourceCommitSha: string | null;
  sourceFetchedAt: string | null;
  sourceFileCount: number | null;
  errorMessage: string | null;
};

export type IndexStatusResponse = {
  repositoryId: string;
  indexStatus: IndexStatus;
  filesTotal: number;
  filesProcessed: number;
  sourceCommitSha: string | null;
  sourceFetchedAt: string | null;
  sourceFileCount: number | null;
  chunkCount: number;
  chunking: ChunkProgress | null;
  embedding: EmbeddingProgress | null;
  indexedAt: string | null;
  errorMessage: string | null;
};

export type ChatSession = {
  commitSha: string;
  updatedAt: string;
  id: string;
  repositoryId: string;
  title: string;
  createdAt: string;
};

export type Citation = {
  filePath: string;
  startLine: number | null;
  endLine: number | null;
  language?: string | null;
  commitSha: string;
  githubUrl: string;
};

export type ChatMessage = {
  requestId: string;
  status: "PENDING" | "COMPLETED" | "FAILED";
  id: string;
  role: "USER" | "ASSISTANT";
  content: string;
  citations: Citation[];
  createdAt: string;
};


export class ApiError extends Error {
  status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export function getApiBaseUrl() {
  return process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080";
}

export function getGithubLoginUrl() {
  return `${getApiBaseUrl()}/oauth2/authorization/github`;
}

async function parseError(res: Response): Promise<string> {
  try {
    const data = await res.json();
    return data.message ?? data.error ?? res.statusText;
  } catch {
    return res.statusText || "Request failed";
  }
}

export async function apiFetch<T>(
  path: string,
  init?: RequestInit,
): Promise<T> {
  const res = await fetch(`${getApiBaseUrl()}${path}`, {
    ...init,
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      ...(init?.headers ?? {}),
    },
  });

  if (res.status === 401 && path !== "/api/auth/me" && typeof window !== "undefined") {
    window.dispatchEvent(new Event("session-expired"));
  }
  if (!res.ok) {
    throw new ApiError(res.status, await parseError(res));
  }

  if (res.status === 204) {
    return undefined as T;
  }

  return res.json() as Promise<T>;
}

export type GithubProfile = {
  githubId: number;
  username: string;
  displayName: string | null;
  avatarUrl: string | null;
  profileUrl: string;
  accountType: string;
  bio: string | null;
  publicRepoCount: number;
};

export type PublicRepository = Pick<Repository,
  "githubRepoId" | "name" | "fullName" | "owner" | "description" | "defaultBranch" | "language"
> & {
  htmlUrl: string;
  ownerAvatarUrl: string | null;
  stars: number;
  forks: number;
  size: number;
  visibility: "public";
  archived: boolean;
  updatedAt: string;
};

export type DiscoveryResult =
  | { type: "PROFILE"; profile: GithubProfile; repositories: PublicRepository[]; repository: null }
  | { type: "REPOSITORY"; profile: null; repositories: []; repository: PublicRepository };

type ProviderStatus = { provider: string; model: string | null; configured: boolean };
type ServerSettings = {
  chat: ProviderStatus;
  embeddings: ProviderStatus;
  indexing: { maxFiles: number; maxFileBytes: number; maxTotalBytes: number; chunkSize: number; chunkOverlap: number };
};

export const api = {
  settings: () => apiFetch<ServerSettings>("/api/settings"),
  discover: (input: string) =>
    apiFetch<DiscoveryResult>("/api/github/discover", {
      method: "POST",
      body: JSON.stringify({ input }),
    }),
  me: () => apiFetch<User>("/api/auth/me"),
  logout: () =>
    apiFetch<void>("/api/auth/logout", {
      method: "POST",
    }),

  importedRepos: () => apiFetch<Repository[]>("/api/repos?importedOnly=true"),
  importRepo: ({ owner, name }: Pick<PublicRepository, "owner" | "name">) =>
    apiFetch<Repository>("/api/repos/import", {
      method: "POST",
      body: JSON.stringify({ owner, repo: name }),
    }),
  refreshRepo: (id: string) =>
    apiFetch<Repository>(`/api/repos/${id}/refresh`, { method: "POST" }),
  removeRepo: (id: string) =>
    apiFetch<void>(`/api/repos/${id}`, { method: "DELETE" }),

  listRepos: (refresh = true) =>
    apiFetch<Repository[]>(`/api/repos?refresh=${refresh}`),
  getRepo: (id: string) => apiFetch<Repository>(`/api/repos/${id}`),
  startIndex: (id: string, repeat = false) =>
    apiFetch<IndexStatusResponse>(`/api/repos/${id}/${repeat ? "reindex" : "index"}`, { method: "POST" }),
  indexStatus: (id: string, signal?: AbortSignal) =>
    apiFetch<IndexStatusResponse>(`/api/repos/${id}/status`, { signal }),
  createSession: (repositoryId: string, title?: string) =>
    apiFetch<ChatSession>("/api/chat/sessions", {
      method: "POST",
      body: JSON.stringify({ repositoryId, title }),
    }),
  listSessions: (repositoryId: string) =>
    apiFetch<ChatSession[]>(
      `/api/chat/sessions?repositoryId=${encodeURIComponent(repositoryId)}`
    ),
  getSession: (sessionId: string) =>
    apiFetch<ChatSession>(`/api/chat/sessions/${sessionId}`),
  renameSession: (sessionId: string, title: string) =>
    apiFetch<ChatSession>(`/api/chat/sessions/${sessionId}`, {
      method: "PATCH",
      body: JSON.stringify({ title }),
    }),
  deleteSession: (sessionId: string) =>
    apiFetch<void>(`/api/chat/sessions/${sessionId}`, { method: "DELETE" }),
  sendMessage: (sessionId: string, content: string, requestId: string) =>
    apiFetch<ChatMessage>(`/api/chat/sessions/${sessionId}/messages`, {
      method: "POST",
      body: JSON.stringify({ content, requestId }),
    }),
  getMessages: (sessionId: string, page = 0, size = 50) =>
    apiFetch<ChatMessage[]>(
      `/api/chat/sessions/${sessionId}/messages?page=${page}&size=${size}`
    ),
};
