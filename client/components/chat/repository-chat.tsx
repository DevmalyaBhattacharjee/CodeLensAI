"use client";

import Link from "next/link";
import { useParams, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowUp, GitBranch, GitCommitHorizontal, PanelLeft, RotateCw, Sparkles, SquarePen } from "lucide-react";
import { api, ApiError, type ChatSession, type ChatMessage, type Repository } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";
import { useRepos, canChat } from "@/hooks/use-repos";
import { useCurrentUser } from "@/hooks/use-auth";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { Sheet, SheetContent, SheetTitle } from "@/components/ui/sheet";
import { ModeToggle } from "@/components/ui/mode-toggle";
import { History } from "./history";
import { Message } from "./message";

const questions = [
  "How is this repository organized?",
  "Where does the application start?",
  "How do I run the tests?",
  "Which files handle authentication?",
];

function explain(error: Error) {
  if (!(error instanceof ApiError)) return "Could not reach the server. Check your connection.";
  if (error.status === 404 || error.status === 403) return "This chat or repository is no longer available.";
  if (error.status === 401) return "Your session expired. Sign in again.";
  if (error.status === 503 && /disabled|not configured/i.test(error.message))
    return "Chat is disabled. Configure Gemini or an optional provider on the server, then retry.";
  if (error.status === 500) return "The server could not complete the request.";
  return error.message;
}

function Unavailable({ reason }: { reason: string }) {
  return <main className="m-auto max-w-md space-y-4 p-6 text-center">
    <h1 className="text-xl font-semibold">Chat unavailable</h1>
    <p role="alert" className="text-muted-foreground">{reason}</p>
    <Button onClick={() => location.reload()}><RotateCw /> Try again</Button>
    <Link className="ml-4 text-sm underline" href="/dashboard">Repositories</Link>
  </main>;
}

export function RepositoryChat() {
  const { repositoryId } = useParams<{ repositoryId: string }>();
  const { data: user } = useCurrentUser();
  const repos = useRepos();
  const repo = repos.data?.find(r => r.id === repositoryId);
  if (repos.isPending || !user) return <Spinner className="m-auto" />;
  if (repos.error) return <Unavailable reason={explain(repos.error)} />;
  if (!repo || repo.unavailable || repo.isPrivate || repo.visibility !== "public")
    return <Unavailable reason="Import a public repository you can access to start chatting." />;
  if (!canChat(repo)) return <Unavailable reason="This repository needs a current, ready index. Check indexing on the dashboard." />;
  return <Workspace key={user.id + repo.id} user={user.id} repo={repo} />;
}

async function readHistory(id: string, signal: AbortSignal) {
  const rows: ChatMessage[] = [];
  for (let page = 0; ; page++) {
    signal.throwIfAborted();
    const batch = await api.getMessages(id, page, 100);
    rows.push(...batch);
    if (batch.length < 100) return rows;
  }
}

type Submission = { content: string; requestId: string; session?: string };

function Workspace({ repo, user }: { repo: Repository; user: string }) {
  const client = useQueryClient();
  const selected = useSearchParams().get("session");
  const [collapsed, collapse] = useState(false);
  const [mobile, openMobile] = useState(false);
  const [draft, setDraft] = useState("");
  const input = useRef<HTMLTextAreaElement>(null);
  const end = useRef<HTMLDivElement>(null);
  const submitting = useRef(false);
  const sessionsKey = [...queryKeys.chat.sessions(repo.id), user];
  const sessions = useQuery({
    queryKey: sessionsKey,
    queryFn: () => api.listSessions(repo.id),
    retry: false,
    gcTime: 0,
  });
  const active = selected ? sessions.data?.find(s => s.id === selected) :
    sessions.data?.find(s => s.commitSha === repo.indexedCommitSha);
  // Keep the open thread stable if another tab changes the session order.
  useEffect(() => {
    if (!selected && active) window.history.replaceState(null, "", "?session=" + active.id);
  }, [selected, active]);
  const id = active?.id;
  const outdated = !!active && active.commitSha !== repo.indexedCommitSha;
  const messagesKey = (session: string) => [...queryKeys.chat.messages(session), user];
  const history = useQuery({
    queryKey: messagesKey(id ?? ""),
    queryFn: ({ signal }) => readHistory(id!, signal),
    enabled: !!id && !outdated,
    retry: false,
    gcTime: 0,
    refetchInterval: query => query.state.data?.at(-1)?.status === "PENDING" ? 5000 : false,
  });
  const rows = history.data ?? [];
  const last = rows.at(-1);
  // The backend expires abandoned reservations after ten minutes.
  const abandoned = last?.status === "PENDING" &&
    history.dataUpdatedAt - Date.parse(last.createdAt) >= 600000;
  const waiting = last?.status === "PENDING" && !abandoned;

  function navigate(session: string) {
    window.history.replaceState(null, "", "?session=" + encodeURIComponent(session));
    openMobile(false);
  }

  const edit = useMutation({
    retry: false,
    mutationFn: async ({ session, title }: { session: string; title?: string }) => {
      if (title) await api.renameSession(session, title);
      else {
        await api.deleteSession(session);
        if (session === id) navigate("new");
        client.removeQueries({ queryKey: messagesKey(session) });
      }
    },
    onSettled: () => sessions.refetch().then(() => undefined),
  });

  const send = useMutation({
    retry: false,
    mutationFn: async (turn: Submission) => {
      let session = turn.session;
      if (!session) {
        const created = await api.createSession(repo.id);
        session = created.id;
        client.setQueryData<ChatSession[]>(sessionsKey, old => [created, ...(old ?? [])]);
        navigate(session);
      }
      try {
        await api.sendMessage(session, turn.content, turn.requestId);
      } catch (error) {
        if (error instanceof ApiError && [403, 404, 409].includes(error.status))
          void client.invalidateQueries({ queryKey: queryKeys.repos.imported(user) });
        throw error;
      } finally {
        await Promise.all([
          client.invalidateQueries({ queryKey: messagesKey(session) }),
          client.invalidateQueries({ queryKey: sessionsKey }),
        ]);
      }
    },
    onSettled: () => { submitting.current = false; input.current?.focus(); },
  });

  const busy = send.isPending || edit.isPending;
  const loading = !!id && history.isLoading;
  const missing = !!selected && selected !== "new" && !active;
  const blocked = busy || waiting || loading || outdated || missing || !!history.error;
  function submit(value: string, key: string = crypto.randomUUID()) {
    const content = value.trim();
    if (!content || blocked || submitting.current) return;
    submitting.current = true;
    setDraft("");
    send.mutate({ session: id, requestId: key, content });
  }

  useEffect(() => {
    end.current?.scrollIntoView({ block: "end" });
  }, [id, rows.length, send.isPending, loading]);

  if (sessions.error) return <Unavailable reason={explain(sessions.error)} />;
  if (!sessions.data) return <Spinner className="m-auto" />;

  function select(session: string) {
    send.reset();
    edit.reset();
    setDraft("");
    navigate(session);
  }
  const sidebar = <History sessions={sessions.data} active={id} busy={busy} select={select}
    error={edit.error ? explain(edit.error) : undefined}
    change={async (session, title) => {
      await edit.mutateAsync({ session, title }).catch(() => undefined);
    }} />;
  const pending = send.isPending && !rows.some(row => row.requestId === send.variables.requestId);
  const failed = last?.status === "FAILED" || abandoned;
  const replay = send.isError && !rows.some(row => row.requestId === send.variables.requestId);

  return (
    <div className="flex h-dvh overflow-hidden bg-background">
      {!collapsed && <aside className="hidden w-72 shrink-0 border-r md:block">{sidebar}</aside>}
      <Sheet open={mobile} onOpenChange={openMobile}>
        <SheetContent side="left" className="p-0">
          <SheetTitle className="sr-only">Conversations</SheetTitle>{sidebar}
        </SheetContent>
      </Sheet>
      <main className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center gap-2 border-b px-3 py-3 sm:px-5">
          <Button variant="ghost" size="icon" className="hidden md:flex" aria-label="Toggle sidebar"
            aria-expanded={!collapsed} onClick={() => collapse(!collapsed)}><PanelLeft /></Button>
          <Button variant="ghost" size="icon" className="md:hidden" aria-label="Show chats"
            onClick={() => openMobile(true)}><PanelLeft /></Button>
          <div className="min-w-0 flex-1">
            <h1 className="truncate text-sm font-semibold">{repo.fullName}</h1>
            <div className="flex items-center gap-1 text-xs text-muted-foreground">
              <GitBranch className="size-3 shrink-0" /><span className="truncate">{repo.defaultBranch}</span>
              <GitCommitHorizontal className="ml-2 size-4 shrink-0" />
              <code title={active?.commitSha ?? repo.indexedCommitSha!}>{(active?.commitSha ?? repo.indexedCommitSha)?.slice(0, 8)}</code>
            </div>
          </div>
          <Button size="icon" variant="ghost" aria-label="New chat" disabled={busy} onClick={() => select("new")}><SquarePen /></Button>
          <ModeToggle />
        </header>
        <section aria-label="Conversation" className="min-h-0 flex-1 overflow-y-auto overscroll-contain">
          <div className="mx-auto flex min-h-full max-w-3xl flex-col gap-6 px-4 py-6 sm:px-6">
            {missing || outdated ? <div className="m-auto space-y-4 text-center">
              <p>{outdated ? "This chat is pinned to an older commit. Start a chat on the current index." : "This conversation is unavailable."}</p>
              <Button onClick={() => select("new")}>New chat</Button>
            </div> : history.error ? <div className="m-auto space-y-3 text-center">
              <p role="alert">{explain(history.error)}</p>
              <Button onClick={() => history.refetch()}>Reload history</Button>
            </div> : loading && !send.isPending ? <Spinner className="m-auto" /> : <>
              {!rows.length && !send.isPending && !send.error && <div className="my-auto space-y-6 py-4">
                <div className="space-y-3 text-center">
                  <div className="mx-auto grid size-12 place-items-center rounded-2xl bg-indigo-500/10 text-indigo-500"><Sparkles /></div>
                  <h2 className="text-2xl font-semibold tracking-tight wrap-anywhere sm:text-3xl">Explore {repo.name}</h2>
                  <p className="text-sm text-muted-foreground">Ask about the code and follow citations to GitHub.</p>
                </div>
                <div className="grid gap-2 sm:grid-cols-2">
                  {questions.map(q => <button key={q} onClick={() => submit(q)} disabled={blocked}
                    className="rounded-2xl border bg-card p-4 text-left text-sm transition hover:border-indigo-400 hover:bg-muted">{q}</button>)}
                </div>
              </div>}
              {rows.map(row => <Message key={row.id} message={row} />)}
              {(pending || replay) && <p className="ml-auto max-w-[90%] rounded-2xl bg-muted px-5 py-3 whitespace-pre-wrap wrap-anywhere">{send.variables?.content}</p>}
              {(send.isPending || waiting) && <p role="status" className="flex items-center gap-2 text-sm text-muted-foreground"><Spinner /> Searching the repository…</p>}
              {!send.isPending && (send.error || failed) && <div role="alert" className="space-y-2 rounded-xl border p-4 text-sm">
                <p>{send.error ? explain(send.error) : "The last answer could not be completed."}</p>
                {!waiting && (replay || failed) && <Button size="sm" variant="outline" disabled={blocked}
                  onClick={() => replay ? submit(send.variables!.content, send.variables!.requestId) : submit(last!.content)}>
                  <RotateCw /> Retry
                </Button>}
              </div>}
            </>}
            <div ref={end} />
          </div>
        </section>
        <footer className="mx-auto w-full max-w-3xl px-3 pb-4 sm:px-6">
          <form onSubmit={e => { e.preventDefault(); submit(draft); }}
            className="flex items-end gap-2 rounded-3xl border bg-card p-2 shadow-sm focus-within:ring-2 focus-within:ring-indigo-500/40">
            <textarea ref={input} rows={1} maxLength={2000} aria-label="Message" placeholder="Ask about this repository…"
              className="min-w-0 max-h-44 min-h-10 flex-1 resize-none bg-transparent px-3 py-2 outline-none [field-sizing:content] sm:text-sm"
              value={draft} onChange={e => setDraft(e.target.value)}
              onKeyDown={e => {
                if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
                  e.preventDefault();
                  if (!e.repeat) submit(draft);
                }
              }} />
            <Button type="submit" disabled={blocked || !draft.trim()} aria-label="Send message"
              className="size-10 rounded-full bg-indigo-600 text-white hover:bg-indigo-500">
              {send.isPending ? <Spinner /> : <ArrowUp />}
            </Button>
          </form>
          <p className="mt-2 text-center text-xs text-muted-foreground">Check answers against the cited code.
            <span className="hidden sm:inline"> Shift + Enter for a new line.</span></p>
        </footer>
      </main>
    </div>
  );
}
