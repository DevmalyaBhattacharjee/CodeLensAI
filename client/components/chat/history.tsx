import { useState } from "react";
import Link from "next/link";
import { ArrowLeft, Pencil, Search, SquarePen, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import type { ChatSession } from "@/lib/api";

export function History({ sessions, active, busy, select, change, error }: {
  sessions: ChatSession[];
  active?: string;
  busy: boolean;
  select: (id: string) => void;
  change: (id: string, title?: string) => Promise<void>;
  error?: string;
}) {
  const [search, setSearch] = useState("");
  const [edit, setEdit] = useState<{ id: string; deleting: boolean }>();
  const visible = sessions.filter(s => s.title.toLowerCase().includes(search.trim().toLowerCase()));
  return (
    <nav className="flex h-full min-h-0 flex-col gap-4 bg-muted/40 p-4" aria-label="Chat history">
      <Link href="/dashboard" className="flex items-center gap-2 py-1 text-sm text-muted-foreground hover:text-foreground">
        <ArrowLeft className="size-4" /> Repositories
      </Link>
      <Button disabled={busy} onClick={() => select("new")} className="justify-start rounded-xl">
        <SquarePen /> New chat
      </Button>
      <div className="relative">
        <Search className="absolute top-2.5 left-3 size-4 text-muted-foreground" />
        <Input aria-label="Search chats" placeholder="Search chats" className="pl-9"
          value={search} onChange={e => setSearch(e.target.value)} />
      </div>
      <h2 className="text-xs font-medium text-muted-foreground">Recent chats</h2>
      {error && <p role="alert" className="text-xs text-destructive">{error}</p>}
      <div className="min-h-0 space-y-1 overflow-y-auto">
        {!visible.length && <p className="text-sm text-muted-foreground">{search ? "No matches" : "No conversations yet"}</p>}
        {visible.map(s => edit?.id === s.id ?
          <form key={s.id} className="space-y-2 rounded-xl border bg-background p-2 text-sm"
            onSubmit={async e => {
              e.preventDefault();
              const title = String(new FormData(e.currentTarget).get("title") ?? "").trim();
              if (!edit.deleting && !title) return;
              await change(s.id, edit.deleting ? undefined : title);
              setEdit(undefined);
            }}>
            {edit.deleting ? <p className="wrap-anywhere">Delete “{s.title}” and all messages?</p> :
              <Input autoFocus required name="title" aria-label="Chat title" defaultValue={s.title} maxLength={120} />}
            <Button type="submit" size="sm" disabled={busy} variant={edit.deleting ? "destructive" : "default"}>
              {edit.deleting ? "Delete" : "Save"}
            </Button>
            <Button type="button" size="sm" variant="ghost" onClick={() => setEdit(undefined)}>Cancel</Button>
          </form> :
          <div key={s.id} className={"group flex items-center rounded-xl px-2 hover:bg-muted " + (s.id === active ? "bg-muted ring-1 ring-inset ring-border" : "")}>
            <button disabled={busy} aria-current={s.id === active} className="min-w-0 flex-1 py-2.5 text-left text-sm" onClick={() => select(s.id)}>
              <span className="block truncate">{s.title}</span>
              <span className="block text-xs text-muted-foreground">{new Date(s.updatedAt).toLocaleDateString()} · {s.commitSha.slice(0, 7)}</span>
            </button>
            <div className="flex text-muted-foreground md:opacity-0 md:group-focus-within:opacity-100 md:group-hover:opacity-100">
              <Button disabled={busy} size="icon-sm" variant="ghost" aria-label={"Rename " + s.title} onClick={() => setEdit({ id: s.id, deleting: false })}><Pencil /></Button>
              <Button disabled={busy} size="icon-sm" variant="ghost" aria-label={"Delete " + s.title} onClick={() => setEdit({ id: s.id, deleting: true })}><Trash2 /></Button>
            </div>
          </div>)}
      </div>
    </nav>
  );
}
