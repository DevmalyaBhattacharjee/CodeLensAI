"use client";

import Link from "next/link";
import { Suspense, useEffect, useRef } from "react";
import { useSearchParams } from "next/navigation";
import { ModeToggle } from "@/components/ui/mode-toggle";
import { BrandMark } from "@/components/layout/app-shell";
import { GitHubIcon } from "@/components/icons/github-icon";
import { buttonVariants } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { useCurrentUser } from "@/hooks/use-auth";
import { ApiError, getGithubLoginUrl } from "@/lib/api";
import { safeNext, rememberDestination, takeDestination } from "@/lib/auth-navigation";

const messages = new Map([
  ["cancelled", "GitHub sign-in was cancelled. You can try again when ready."],
  ["oauth_failed", "GitHub couldn’t complete sign-in. Please try again."],
  ["session", "Your session could not be established. Allow cookies and try again."],
  ["expired", "Your session expired. Sign in to return to your workspace."],
]);

function Login() {
  const params = useSearchParams();
  const error = params.get("error");
  const { data, isPending, error: failure } = useCurrentUser();
  const next = safeNext(params.get("next"));
  const resumed = useRef(false);
  useEffect(() => {
    if (data && !failure && !resumed.current) {
      resumed.current = true;
      location.replace(next);
    }
  }, [data, failure, next]);

  const notice = error ? messages.get(error) ?? "Sign-in failed. Please try again."
    : params.has("logout") ? "You’ve signed out." : null;
  return (
    <div className="flex min-h-svh flex-col bg-linear-to-b from-indigo-500/5 to-background">
      <header className="mx-auto flex w-full max-w-5xl items-center justify-between p-5">
        <Link href="/"><BrandMark /></Link><ModeToggle />
      </header>
      <main className="m-auto w-full max-w-md px-5 pb-16">
        <section className="space-y-6 rounded-3xl border bg-card p-7 text-center shadow-sm sm:p-9">
          <GitHubIcon className="mx-auto size-11" />
          <div className="space-y-2">
            <h1 className="text-2xl font-semibold tracking-tight">Sign in to CodeLensAI</h1>
            <p className="text-sm leading-6 text-muted-foreground">Explore public repositories and pick up your conversations where you left off.</p>
          </div>
          {notice && <p role="status" className="rounded-xl bg-muted p-3 text-sm">{notice}</p>}
          {failure && !(failure instanceof ApiError && failure.status === 401) &&
            <p role="alert" className="text-sm text-destructive">Couldn’t check your session. Check your connection and reload.</p>}
          {isPending || (data && !failure) ? <Spinner className="mx-auto" /> :
            <a href={getGithubLoginUrl()} className={buttonVariants({ size: "lg", className: "w-full" })}
              onClick={() => rememberDestination(error === "cancelled" || error === "oauth_failed" ? takeDestination() : next)}>
              <GitHubIcon /> Continue with GitHub
            </a>}
          <p className="text-xs leading-5 text-muted-foreground">Review the permissions on GitHub. CodeLensAI currently indexes public repositories only.</p>
        </section>
        <Link href="/#how-it-works" className="mt-6 block text-center text-sm hover:underline">How it works</Link>
      </main>
    </div>
  );
}

export default function LoginPage() {
  return <Suspense fallback={<Spinner className="m-auto" />}><Login /></Suspense>;
}
