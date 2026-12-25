"use client";

import Link from "next/link";
import { useQueries } from "@tanstack/react-query";
import { ArrowUpRight, Compass, MessageSquare } from "lucide-react";
import { AppShell } from "@/components/layout/app-shell";
import { RequireAuth } from "@/components/providers/require-auth";
import { Button, buttonVariants } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { statusLabels } from "@/components/dashboard/repository-card";
import { useCurrentUser } from "@/hooks/use-auth";
import { useRepos, canChat, processing } from "@/hooks/use-repos";
import { api } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";

function Overview() {
  const { data: user } = useCurrentUser();
  const repos = useRepos();
  const all = repos.data ?? [];
  const indexed = all.filter(r => r.indexedCommitSha && !r.unavailable);
  const queries = useQueries({
    queries: indexed.map(repo => ({
      queryKey: [...queryKeys.chat.sessions(repo.id), user?.id],
      queryFn: () => api.listSessions(repo.id),
      retry: false,
      gcTime: 0,
    })),
  });
  if (repos.isPending) return <Spinner className="m-auto" />;
  if (repos.error) return <div className="m-auto space-y-3 text-center">
    <p role="alert">Couldn’t load repositories.</p><Button onClick={() => repos.refetch()}>Retry</Button>
  </div>;

  const sessions = queries.flatMap((q, i) => q.error ? [] :
    (q.data ?? []).map(chat => ({ chat, repo: indexed[i] })))
    .sort((a, b) => Date.parse(b.chat.updatedAt) - Date.parse(a.chat.updatedAt));
  const loading = queries.some(q => q.isPending);
  const partial = queries.some(q => q.error) || all.some(r => r.unavailable);
  const ready = all.filter(canChat);
  const recent = [...all].sort((a, b) =>
    Date.parse(b.importedAt ?? b.createdAt) - Date.parse(a.importedAt ?? a.createdAt)).slice(0, 5);

  return <div className="mx-auto w-full max-w-6xl space-y-7 p-4 sm:p-8">
    <header className="flex flex-wrap items-center justify-between gap-4">
      <div><h2 className="text-2xl font-semibold tracking-tight">Your workspace</h2>
        <p className="mt-1 text-sm text-muted-foreground">Track indexing and return to recent chats.</p></div>
      <div className="flex flex-wrap gap-2">
        <Link href="/dashboard?tab=explore" className={buttonVariants({ variant: "outline" })}><Compass />Discover</Link>
        {ready.length > 0 && <Link href={"/chat/" + ready[0].id + "?session=new"} className={buttonVariants()}>
          <MessageSquare />Chat with <span className="max-w-32 truncate">{ready[0].name}</span>
        </Link>}
      </div>
    </header>
    <div className="grid grid-cols-2 gap-3 lg:grid-cols-5">
      {[
        ["Repositories", all.length], ["Ready to chat", ready.length],
        ["In progress", all.filter(r => processing(r.indexStatus)).length],
        ["Failed indexes", all.filter(r => r.indexStatus === "FAILED").length],
        ["Chat sessions", loading ? "…" : sessions.length + (partial ? "+" : "")],
      ].map(([name, value]) => <div key={name} className="rounded-2xl border bg-card p-4">
        <p className="text-sm text-muted-foreground">{name}</p>
        <p className="mt-2 text-3xl font-semibold tabular-nums">{value}</p>
      </div>)}
    </div>
    <div className="grid gap-5 lg:grid-cols-2">
      <section className="min-w-0 rounded-2xl border bg-card p-5">
        <h2 className="mb-3 font-semibold">Recent conversations</h2>
        {partial && <p role="status" className="mb-2 text-sm text-muted-foreground">Only accessible histories are counted.
          <Button size="sm" variant="link" onClick={() => { repos.refetch(); queries.forEach(q => q.refetch()); }}>Retry</Button></p>}
        {loading && <Spinner />}
        {!loading && !sessions.length && <p className="text-sm text-muted-foreground">Open an indexed repository to start a conversation.</p>}
        {sessions.slice(0, 5).map(({ chat, repo }) => {
          const current = canChat(repo) && repo.indexedCommitSha === chat.commitSha;
          return <Link key={chat.id} href={current ? "/chat/" + repo.id + "?session=" + chat.id : "/dashboard"}
            className="block border-b py-3 last:border-0 hover:text-indigo-500">
            <p className="truncate text-sm font-medium">{chat.title}</p>
            <p className="truncate text-xs text-muted-foreground">{repo.fullName} · {new Date(chat.updatedAt).toLocaleDateString()}
              {!current && " · Check index"}</p>
          </Link>;
        })}
      </section>
      <section className="min-w-0 rounded-2xl border bg-card p-5">
        <h2 className="mb-3 font-semibold">Recently imported</h2>
        {!recent.length && <Link className="text-sm underline" href="/dashboard?tab=explore">Find your first repository</Link>}
        {recent.map(repo => <Link key={repo.id} href={canChat(repo) ? "/chat/" + repo.id : "/dashboard"}
          className="flex items-center justify-between gap-2 border-b py-3 last:border-0 hover:text-indigo-500">
          <div className="min-w-0"><p className="truncate text-sm font-medium">{repo.fullName}</p>
            <p className="text-xs text-muted-foreground">{repo.unavailable ? "Unavailable" : statusLabels[repo.indexStatus]} · {new Date(repo.importedAt ?? repo.createdAt).toLocaleDateString()}</p></div>
          <ArrowUpRight className="size-4 shrink-0" />
        </Link>)}
      </section>
    </div>
  </div>;
}

export default function OverviewPage() {
  return <RequireAuth><AppShell title="Overview"><Overview /></AppShell></RequireAuth>;
}
