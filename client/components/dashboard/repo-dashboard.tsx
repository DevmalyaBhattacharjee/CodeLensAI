"use client";

import { useSearchParams } from "next/navigation";
import { useState, type ReactNode } from "react";
import { ArrowUpRight, Check, CircleCheck, CircleAlert, Clock, Compass, FolderGit2, RefreshCw, Search, Trash2, X } from "lucide-react";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { Skeleton } from "@/components/ui/skeleton";
import { useCurrentUser } from "@/hooks/use-auth";
import { RepositoryGrid, RepositorySkeletons } from "./repository-grid";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { useDiscovery } from "@/hooks/use-discovery";
import { useRepos } from "@/hooks/use-repos";
import { useImportRepo } from "@/hooks/use-import-repo";
import { useRefreshRepo } from "@/hooks/use-refresh-repo";
import { useRemoveRepo } from "@/hooks/use-remove-repo";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent,
  AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import type { DiscoveryResult, PublicRepository, Repository } from "@/lib/api";

export function RepoDashboard() {
  const [input, setInput] = useState("");
  const discovery = useDiscovery();
  const repos = useRepos();
  const { data: user } = useCurrentUser();
  const tab = useSearchParams().get("tab") === "explore" ? "explore" : "mine";
  function setTab(value: string) {
    window.history.replaceState(null, "", value === "explore" ? "/dashboard?tab=explore" : "/dashboard");
  }
  const importer = useImportRepo();
  const refresh = useRefreshRepo();
  const remove = useRemoveRepo();
  const [selected, setSelected] = useState<Repository | null>(null);
  const [notice, setNotice] = useState<{ error: boolean; message: string } | null>(null);
  const busy = importer.isPending || refresh.isPending || remove.isPending;
  const imported = new Set(repos.data?.map(repo => repo.githubRepoId));

  async function run(action: () => Promise<unknown>, message: string) {
    if (busy) return;
    setNotice(null);
    try {
      await action();
      setNotice({ error: false, message });
    } catch (error) {
      setNotice({ error: true, message: error instanceof Error ? error.message : "Request failed." });
    }
  }

  function importButton(repo: PublicRepository) {
    if (imported.has(repo.githubRepoId)) return <span className="inline-flex items-center gap-1 text-xs text-muted-foreground"><Check className="size-4" />Imported</span>;
    const pending = importer.isPending && importer.variables.name === repo.name && importer.variables.owner === repo.owner;
    return (
      <Button size="sm" disabled={busy || !repos.data}
        onClick={() => run(() => importer.mutateAsync(repo), `Imported ${repo.fullName}.`)}>
        {pending ? "Importing..." : "Import"}
      </Button>
    );
  }

  return (
    <section className="@container mx-auto w-full min-w-0 max-w-[1400px] space-y-6 p-4 md:p-7 lg:p-9">
      {user && <header className="flex items-center gap-4">
        <Avatar size="lg" className="ring-2 ring-primary/20 ring-offset-2 ring-offset-background">
          {user.avatarUrl && <AvatarImage src={user.avatarUrl} alt="" />}
          <AvatarFallback>{user.githubUsername[0]}</AvatarFallback>
        </Avatar>
        <div className="min-w-0">
          <h2 className="text-xl font-semibold tracking-tight wrap-anywhere sm:text-2xl">
            Welcome back, {user.displayName || user.githubUsername}
          </h2>
          <a className="text-sm text-muted-foreground hover:text-primary" href={`https://github.com/${user.githubUsername}`} target="_blank" rel="noopener noreferrer">
            @{user.githubUsername} <ArrowUpRight className="inline size-3.5" />
          </a>
        </div>
      </header>}
      <Statistics repos={repos.data} loading={repos.isPending} />
      {repos.pollingError && <p role="alert" className="text-sm text-destructive">
        Could not update indexing progress. Retrying... {repos.pollingError.message}
      </p>}
      {repos.error && <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-destructive/30 p-3 text-sm text-destructive">
        Could not load your repositories. {repos.error.message}
        <Button size="sm" variant="outline" onClick={() => repos.refetch()}>Retry</Button>
      </div>}
      {notice && (
        <div role={notice.error ? "alert" : "status"}
          className={`sticky top-16 z-10 flex items-center justify-between gap-2 rounded-xl border bg-card px-4 py-2 text-sm shadow-sm ${notice.error ? "text-destructive" : ""}`}>
          <span className="wrap-anywhere">{notice.message}</span>
          <Button variant="ghost" size="sm" aria-label="Dismiss notification" onClick={() => setNotice(null)}><X /></Button>
        </div>
      )}
      <Tabs value={tab} onValueChange={value => setTab(String(value))} className="gap-5">
        <TabsList variant="line" aria-label="Repositories" className="w-full justify-start border-b pb-2 group-data-horizontal/tabs:h-auto">
          <TabsTrigger value="mine" className="flex-none text-xs @sm:text-sm"><FolderGit2 className="hidden @sm:block" />My Repositories</TabsTrigger>
          <TabsTrigger value="explore" className="flex-none text-xs @sm:text-sm"><Compass className="hidden @sm:block" />Explore Repositories</TabsTrigger>
        </TabsList>
        <TabsContent value="mine" keepMounted>
          {repos.isPending && <RepositorySkeletons />}
          {repos.data?.length === 0 && (
            <div className="flex flex-col items-center rounded-2xl border border-dashed bg-muted/20 px-4 py-14 text-center">
              <div className="mb-4 rounded-2xl bg-primary/10 p-4 text-primary"><FolderGit2 className="size-7" /></div>
              <h3 className="text-lg font-semibold">Import your first repository</h3>
              <p className="mt-1 mb-5 max-w-sm text-muted-foreground">Find a public project on GitHub and save it here to track its metadata and indexing status.</p>
              <Button onClick={() => setTab("explore")}><Compass />Explore repositories</Button>
            </div>
          )}
          {!!repos.data?.length && <RepositoryGrid repos={repos.data} saved actions={repo => (
            <>
              <Button size="sm" variant="outline" disabled={busy} aria-label={`Refresh ${repo.fullName}`}
                onClick={() => run(() => refresh.mutateAsync(repo.id), `Refreshed ${repo.fullName}.`)}>
                {refresh.isPending && refresh.variables === repo.id ? <Spinner /> : <RefreshCw />} Refresh
              </Button>
              <Button size="sm" variant="ghost" disabled={busy} className="text-destructive"
                aria-label={`Remove ${repo.fullName}`} title="Remove repository" onClick={() => setSelected(repo)}>
                {remove.isPending && remove.variables === repo.id ? <Spinner /> : <Trash2 />}
              </Button>
            </>
          )} />}
        </TabsContent>
        <TabsContent value="explore" keepMounted className="space-y-5">
          <form className="space-y-3 rounded-2xl border bg-linear-to-br from-primary/5 to-card p-5 @xl:p-7" onSubmit={(event) => {
            event.preventDefault();
            if (input.trim() && !discovery.isPending) discovery.mutate(input.trim());
          }}>
            <label htmlFor="github-input" className="text-lg font-semibold">
              Explore public repositories
            </label>
            <p className="text-sm text-muted-foreground">
              Enter a GitHub profile or repository URL, a username, or owner/repository.
            </p>
            <div className="flex flex-col gap-2 @md:flex-row">
              <Input id="github-input" className="h-10" required maxLength={256}
                placeholder="e.g. spring-projects/spring-boot"
                value={input} disabled={discovery.isPending}
                onChange={(event) => {
                  setInput(event.target.value);
                  if (!discovery.isIdle) discovery.reset();
                }} />
              <Button type="submit" className="h-10" disabled={!input.trim() || discovery.isPending}>
                {discovery.isPending ? <Spinner /> : <Search />}
                {discovery.isPending ? "Exploring..." : "Explore"}
              </Button>
            </div>
          </form>
          {discovery.error && <p role="alert" className="text-sm text-destructive">{discovery.error.message}</p>}
          {discovery.isPending && <RepositorySkeletons />}
          {discovery.data && <Results result={discovery.data} importButton={importButton} />}
        </TabsContent>
      </Tabs>
      <AlertDialog open={!!selected} onOpenChange={open => { if (!open) setSelected(null); }}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Remove {selected?.fullName}?</AlertDialogTitle>
            <AlertDialogDescription>
              This removes the import from your dashboard. The GitHub repository and other users&apos; imports stay intact.
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancel</AlertDialogCancel>
            <AlertDialogAction variant="destructive" disabled={busy} onClick={() => {
              if (!selected) return;
              setSelected(null);
              void run(() => remove.mutateAsync(selected.id), `Removed ${selected.fullName}.`);
            }}>Remove</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </section>
  );
}

function Results({ result, importButton }: {
  result: DiscoveryResult;
  importButton: (repo: PublicRepository) => ReactNode;
}) {
  const profile = result.profile;
  const repos = result.type === "PROFILE" ? result.repositories : [result.repository];
  return (
    <div className="space-y-4">
      {profile && (
        <div className="flex gap-3 rounded-xl border bg-card p-4">
          <Avatar size="lg">
            {profile.avatarUrl && <AvatarImage src={profile.avatarUrl} alt="" />}
            <AvatarFallback>{profile.username[0]}</AvatarFallback>
          </Avatar>
          <div className="min-w-0 wrap-anywhere">
            <a className="font-semibold hover:underline" href={profile.profileUrl} target="_blank" rel="noopener noreferrer">
              {profile.displayName || profile.username} <ArrowUpRight className="inline size-4" />
            </a>
            <p className="text-sm text-muted-foreground">
              @{profile.username} &middot; {profile.accountType} &middot; {profile.publicRepoCount} public repositories
            </p>
            {profile.bio && <p className="mt-2 text-sm wrap-anywhere">{profile.bio}</p>}
          </div>
        </div>
      )}
      {repos.length ? <RepositoryGrid repos={repos} actions={importButton} /> : (
        <p role="status" className="rounded-xl border border-dashed p-8 text-center text-muted-foreground">No public repositories found.</p>
      )}
    </div>
  );
}

function Statistics({ repos, loading }: { repos?: Repository[]; loading: boolean }) {
  const cards = [
    { label: "Total imported", value: repos?.length, icon: FolderGit2, color: "bg-primary/10 text-primary" },
    { label: "Indexed", value: repos?.filter(r => r.indexStatus === "READY").length, icon: CircleCheck,
      color: "bg-emerald-500/10 text-emerald-700 dark:text-emerald-400" },
    { label: "Pending", value: repos?.filter(r => ["NOT_INDEXED", "PENDING", "INDEXING"].includes(r.indexStatus)).length,
      icon: Clock, color: "bg-amber-500/10 text-amber-700 dark:text-amber-400" },
    { label: "Failed", value: repos?.filter(r => r.indexStatus === "FAILED").length, icon: CircleAlert,
      color: "bg-destructive/10 text-destructive" },
  ];
  return (
    <dl className="grid grid-cols-2 gap-3 @2xl:grid-cols-4">
      {cards.map(({ label, value, icon: Icon, color }) => (
        <div key={label} className="relative flex min-w-0 flex-col gap-2 rounded-2xl border bg-card p-4 shadow-xs @xl:p-5">
          <dt className="text-xs font-medium text-muted-foreground @xl:text-sm">{label}</dt>
          <dd className="text-3xl font-semibold tracking-tight tabular-nums">
            {loading ? <Skeleton className="h-9 w-12" /> : value ?? "-"}
          </dd>
          <span className={`absolute right-3 bottom-4 rounded-lg p-2 ${color}`}><Icon className="size-4" /></span>
        </div>
      ))}
    </dl>
  );
}
