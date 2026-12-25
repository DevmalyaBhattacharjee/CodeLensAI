"use client";

import { useQuery } from "@tanstack/react-query";
import { useTheme } from "next-themes";
import { LogOut } from "lucide-react";
import { AppShell } from "@/components/layout/app-shell";
import { RequireAuth } from "@/components/providers/require-auth";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { useCurrentUser, useLogout } from "@/hooks/use-auth";
import { api } from "@/lib/api";

function Settings() {
  const { data: user } = useCurrentUser();
  const logout = useLogout();
  const { theme, setTheme } = useTheme();
  const settings = useQuery({ queryKey: ["settings", user?.id], queryFn: api.settings, retry: false });
  const limits = settings.data?.indexing;
  return <div className="mx-auto w-full max-w-3xl space-y-5 p-4 sm:p-8 [&_section]:space-y-4 [&_section]:rounded-2xl [&_section]:border [&_section]:bg-card [&_section]:p-5 [&_h2]:font-semibold">
    <section>
      <h2>GitHub account</h2>
      <div className="flex flex-wrap items-center gap-4">
        <Avatar size="lg"><AvatarImage src={user?.avatarUrl ?? undefined} alt="" />
          <AvatarFallback>{user?.githubUsername[0]}</AvatarFallback></Avatar>
        <div className="min-w-0 flex-1 wrap-anywhere">
          <p className="font-medium">{user?.displayName || user?.githubUsername}</p>
          <a className="text-sm underline" href={"https://github.com/" + user?.githubUsername} target="_blank" rel="noopener noreferrer">@{user?.githubUsername}</a>
          <p className="text-xs text-muted-foreground">GitHub ID {user?.githubId}</p>
        </div>
        <Button variant="outline" disabled={logout.isPending} onClick={() => logout.mutate()}><LogOut />Log out</Button>
      </div>
      {logout.isError && <p role="alert">Logout failed. Check your connection and retry.</p>}
    </section>
    <section>
      <h2>Appearance</h2>
      <div className="flex flex-wrap gap-2">
        {["light", "dark", "system"].map(value => <Button key={value} className="capitalize"
          aria-pressed={theme === value} variant={theme === value ? "default" : "outline"}
          onClick={() => setTheme(value)}>{value}</Button>)}
      </div>
    </section>
    {settings.isPending ? <Spinner /> : settings.error ? <section>
      <p role="alert">Couldn’t load server settings.</p><Button onClick={() => settings.refetch()}>Retry</Button>
    </section> : limits && <>
      <section>
        <h2>AI configuration</h2>
        {([["Chat", settings.data.chat], ["Embeddings", settings.data.embeddings]] as const).map(([label, status]) =>
          <div key={label} className="flex flex-wrap items-center justify-between gap-2 text-sm">
            <div className="min-w-0"><p>{label}</p>
              <p className="text-muted-foreground wrap-anywhere">{status.provider}{status.model && " · " + status.model}</p>
            </div>
            <span className="rounded-md bg-muted px-2 py-1 text-xs">{status.provider === "disabled" ? "Disabled" : status.configured ? "Configured" : "Setup required"}</span>
          </div>)}
        <p className="text-xs text-muted-foreground">Managed on the server. Configuration status does not check connectivity or billing eligibility.</p>
      </section>
      <section>
        <h2>Indexing limits</h2>
        <dl className="divide-y text-sm">
          {[
            ["Files per repository", limits.maxFiles],
            ["Bytes per file", limits.maxFileBytes],
            ["Bytes per repository", limits.maxTotalBytes],
            ["Tokens per chunk", limits.chunkSize],
            ["Overlapping tokens", limits.chunkOverlap],
          ].map(([name, value]) => <div className="flex justify-between gap-3 py-3" key={name}>
            <dt className="text-muted-foreground">{name}</dt><dd className="tabular-nums">{value.toLocaleString()}</dd>
          </div>)}
        </dl>
      </section>
    </>}
  </div>;
}

export default function SettingsPage() {
  return <RequireAuth><AppShell title="Settings"><Settings /></AppShell></RequireAuth>;
}
