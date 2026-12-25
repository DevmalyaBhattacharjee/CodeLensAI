"use client";

import { useEffect } from "react";
import { useCurrentUser } from "@/hooks/use-auth";
import { ApiError } from "@/lib/api";
import { loginPath } from "@/lib/auth-navigation";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";

export function RequireAuth({ children }: { children: React.ReactNode }) {
  const { data, error, refetch } = useCurrentUser();
  const expired = error instanceof ApiError && error.status === 401;
  useEffect(() => {
    const signIn = () => location.replace(loginPath(location.pathname + location.search, "expired"));
    if (expired) signIn();
    const restore = (event: PageTransitionEvent) => { if (event.persisted) location.reload(); };
    window.addEventListener("session-expired", signIn);
    window.addEventListener("pageshow", restore);
    return () => {
      window.removeEventListener("session-expired", signIn);
      window.removeEventListener("pageshow", restore);
    };
  }, [expired]);

  if (error && !expired) return <div className="m-auto space-y-4 p-6 text-center">
    <p role="alert">Could not verify your session. Check your connection.</p>
    <Button onClick={() => refetch()}>Retry</Button>
  </div>;
  if (!data || error) return <Spinner className="m-auto" aria-label="Checking session" />;
  return <>{children}</>;
}
