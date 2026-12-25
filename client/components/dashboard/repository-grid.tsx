import { useState, type ReactNode } from "react";
import { Search } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { NativeSelect } from "@/components/ui/native-select";
import { Skeleton } from "@/components/ui/skeleton";
import { getLanguageLabel } from "@/components/icons/language-icon";
import { RepositoryCard, statusLabels, lastUpdate, type CardRepo } from "./repository-card";

const grid = "grid gap-4 @2xl:grid-cols-2 @6xl:grid-cols-3";

export function RepositorySkeletons() {
  return (
    <div role="status" className={grid}>
      <span className="sr-only">Loading repositories...</span>
      {[0, 1, 2].map(i => <Skeleton key={i} className="h-64 rounded-2xl" />)}
    </div>
  );
}

export function RepositoryGrid<T extends CardRepo>({ repos, saved = false, actions }: {
  repos: T[];
  saved?: boolean;
  actions: (repo: T) => ReactNode;
}) {
  const [search, setSearch] = useState("");
  const [language, setLanguage] = useState("");
  const [status, setStatus] = useState("");
  const [sort, setSort] = useState(saved ? "imported" : "stars");
  const [limit, setLimit] = useState(12);
  const languages = [...new Set(repos.map(repo => getLanguageLabel(repo.language)))].sort();
  const query = search.trim().toLowerCase();
  const visible = repos.filter(repo => {
    const label = getLanguageLabel(repo.language);
    const state = "indexStatus" in repo ? repo.indexStatus : null;
    return (!language || label === language) && (!status || status === state) &&
      [repo.fullName, label, state && statusLabels[state]].some(text => text?.toLowerCase().includes(query));
  });
  // Imported rows already arrive newest first from the personal list endpoint.
  if (sort === "stars") visible.sort((a, b) => (b.stars ?? 0) - (a.stars ?? 0));
  if (sort === "updated") visible.sort((a, b) => Date.parse(lastUpdate(b)) - Date.parse(lastUpdate(a)));

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap gap-2" onChange={() => setLimit(12)}>
        <div className="relative min-w-0 grow basis-full @3xl:basis-48">
          <Search className="pointer-events-none absolute top-2 left-3 size-4 text-muted-foreground" />
          <Input type="search" aria-label="Search repositories" className="pl-9"
            placeholder="Search name or language" value={search} onChange={e => setSearch(e.target.value)} />
        </div>
        <NativeSelect className="min-w-0 grow basis-32" aria-label="Language" value={language} onChange={e => setLanguage(e.target.value)}>
          <option value="">All languages</option>
          {languages.map(value => <option key={value}>{value}</option>)}
        </NativeSelect>
        {saved && <NativeSelect className="min-w-0 grow basis-32" aria-label="Indexing status" value={status} onChange={e => setStatus(e.target.value)}>
          <option value="">All statuses</option>
          {Object.entries(statusLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </NativeSelect>}
        <NativeSelect className="min-w-0 grow basis-36" aria-label="Sort repositories" value={sort} onChange={e => setSort(e.target.value)}>
          {saved && <option value="imported">Latest import</option>}
          <option value="updated">Last updated</option>
          <option value="stars">Most stars</option>
        </NativeSelect>
      </div>
      <div className="flex items-center justify-between text-xs text-muted-foreground">
        <p role="status">{visible.length} of {repos.length} repositories</p>
        {(search || status || language) && <button className="text-primary hover:underline" onClick={() => {
          setSearch(""); setLanguage(""); setStatus(""); setLimit(12);
        }}>Clear filters</button>}
      </div>
      {!visible.length && <p className="rounded-xl border border-dashed p-8 text-center text-muted-foreground">No repositories match these filters.</p>}
      <div className={grid}>
        {visible.slice(0, limit).map(repo => <RepositoryCard key={repo.githubRepoId} repo={repo} actions={actions(repo)} />)}
      </div>
      {limit < visible.length && <Button className="mx-auto flex" variant="outline" onClick={() => setLimit(limit + 12)}>Show more</Button>}
    </div>
  );
}
