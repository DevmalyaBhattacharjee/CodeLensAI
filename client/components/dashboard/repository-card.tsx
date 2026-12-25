import Link from "next/link";
import { canChat, processing, useRepoMutation } from "@/hooks/use-repos";
import { api } from "@/lib/api";
import type { ReactNode } from "react";
import { ArrowUpRight, GitBranch, GitFork, Layers, MessageSquare, Star } from "lucide-react";
import { LanguageIcon, getLanguageLabel } from "@/components/icons/language-icon";
import { Button, buttonVariants } from "@/components/ui/button";
import type { IndexStatus, PublicRepository, Repository } from "@/lib/api";

export type CardRepo = Repository | PublicRepository;

export const statusLabels: Record<IndexStatus, string> = {
  NOT_INDEXED: "Not indexed",
  PENDING: "Pending",
  INDEXING: "Indexing",
  READY: "Indexed",
  FAILED: "Failed",
};

export function lastUpdate(repo: CardRepo) {
  return "githubUpdatedAt" in repo ? repo.githubUpdatedAt ?? repo.updatedAt : repo.updatedAt;
}

export function RepositoryCard({ repo, actions }: { repo: CardRepo; actions: ReactNode }) {
  const saved = "id" in repo ? repo : null;
  const unavailable = saved?.unavailable;
  return (
    <article className="flex min-w-0 flex-col rounded-2xl border bg-card text-card-foreground shadow-xs transition-colors hover:border-primary/40">
      <div className="flex flex-1 flex-col gap-4 p-4 sm:p-5">
        <div className="flex items-center gap-3">
          <LanguageIcon language={repo.language} size="lg" />
          <div className="min-w-0 flex-1">
            <p className="truncate text-xs text-muted-foreground">{repo.owner}</p>
            <h3 className="font-semibold wrap-anywhere" title={repo.fullName}>{repo.name}</h3>
          </div>
          {saved && (
            <span className={`shrink-0 rounded-md px-2 py-1 text-xs font-medium ${saved.indexStatus === "READY"
              ? "bg-emerald-500/10 text-emerald-700 dark:text-emerald-400"
              : saved.indexStatus === "FAILED" ? "bg-destructive/10 text-destructive" : "bg-muted text-muted-foreground"}`}>
              {statusLabels[saved.indexStatus]}
            </span>
          )}
        </div>
        <p className="line-clamp-2 text-sm text-muted-foreground wrap-anywhere" title={repo.description ?? undefined}>
          {repo.description || "No description provided."}
        </p>
        <div className="mt-auto flex flex-wrap items-center gap-x-4 gap-y-2 text-xs">
          <span>{getLanguageLabel(repo.language)}</span>
          <span className="inline-flex items-center gap-1" title="Stars">
            <Star className="size-3.5 text-amber-500" />{repo.stars?.toLocaleString() ?? "-"}<span className="sr-only"> stars</span>
          </span>
          <span className="inline-flex items-center gap-1" title="Forks">
            <GitFork className="size-3.5" />{repo.forks?.toLocaleString() ?? "-"}<span className="sr-only"> forks</span>
          </span>
          <span className="inline-flex min-w-0 items-center gap-1 text-muted-foreground">
            <GitBranch className="size-3.5 shrink-0" /><span className="truncate" title={repo.defaultBranch}>{repo.defaultBranch}</span>
          </span>
        </div>
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-muted-foreground">
          <span className={unavailable ? "text-destructive" : "inline-flex items-center gap-1.5"}>
            {!unavailable && <span className="size-1.5 rounded-full bg-emerald-500" />}
            {unavailable ? "Unavailable on GitHub" : "Public"}
          </span>
          {repo.archived && <span>Archived</span>}
          {repo.size != null && <span>{repo.size.toLocaleString()} KB</span>}
          <span>Updated {new Date(lastUpdate(repo)).toLocaleDateString()}</span>
          {saved?.importedAt && <span>Imported {new Date(saved.importedAt).toLocaleDateString()}</span>}
        </div>
        {unavailable && <p className="text-xs text-destructive">Showing the last public details.</p>}
        {saved && <IndexControls repo={saved} />}
      </div>
      <footer className="flex flex-wrap items-center justify-between gap-2 border-t px-4 py-3 sm:px-5">
        {repo.htmlUrl && <a href={repo.htmlUrl} target="_blank" rel="noopener noreferrer"
          className="inline-flex items-center gap-1 text-xs font-medium text-primary hover:underline">
          View on GitHub <ArrowUpRight className="size-3.5" />
        </a>}
        <div className="ml-auto flex items-center gap-1">{actions}</div>
      </footer>
    </article>
  );
}

function IndexControls({ repo }: { repo: Repository }) {
  const repeat = !!repo.sourceFetchedAt || !!repo.indexedCommitSha || repo.indexStatus === "READY";
  const start = useRepoMutation((id: string) => api.startIndex(id, repeat));
  const active = processing(repo.indexStatus);
  const embedding = repo.embedding?.active ? repo.embedding : null;
  const phase = embedding
    ? { filesTotal: embedding.total, filesProcessed: embedding.processed }
    : repo.chunking ?? repo;
  return (
    <div className="space-y-2">
      {active && (
        <div role="status" className="space-y-1 text-xs text-muted-foreground">
          <p>{embedding
            ? `Embedding progress: ${embedding.processed} of ${embedding.total} (includes reused vectors)`
            : repo.chunking
            ? `Chunking files: ${phase.filesProcessed} of ${phase.filesTotal} \u00b7 ${repo.chunking.chunksCreated} chunks`
            : repo.indexStatus === "PENDING" ? "Queued" : repo.filesTotal
            ? `Checking files: ${repo.filesProcessed} of ${repo.filesTotal}` : "Reading repository tree..."}</p>
          <progress className="h-1.5 w-full accent-primary" aria-label={embedding ? "Embedding progress" : repo.chunking ? "Chunking progress" : "File progress"}
            max={phase.filesTotal || 1} value={phase.filesTotal ? phase.filesProcessed : undefined} />
        </div>
      )}
      {!active && repo.sourceFetchedAt && (
        <p className="text-xs text-muted-foreground">
          {repo.indexStatus === "FAILED" ? "Previous snapshot" : repo.indexStatus === "READY" ? "Indexed" : "Source prepared"} &middot; {repo.sourceFileCount} files &middot;{" "}
          {repo.chunkCount.toLocaleString()} {repo.chunkCount === 1 ? "chunk" : "chunks"} &middot; <code>{repo.sourceCommitSha?.slice(0, 8)}</code>
        </p>
      )}
      {!active && repo.embedding?.notice && (
        <p className="text-xs text-muted-foreground">{repo.embedding.notice}</p>
      )}
      {!active && (start.error || repo.errorMessage) && (
        <p role="alert" className="text-xs text-destructive">{start.error?.message ?? repo.errorMessage}</p>
      )}
      <div className="flex flex-wrap gap-2">
        <Button size="sm" variant="outline" disabled={active || start.isPending || repo.unavailable}
          onClick={() => start.mutate(repo.id)}>
          <Layers />{active ? "Processing..." : start.isPending ? "Starting..." : repeat ? "Re-index" : "Index"}
        </Button>
         {canChat(repo) ? (
          <Link className={buttonVariants({ size: "sm", variant: "outline" })} href={"/chat/" + repo.id}>
            <MessageSquare />Open Chat
          </Link>
        ) : <Button disabled size="sm" variant="outline"><MessageSquare />Open Chat</Button>}
      </div>
    </div>
  );
}
