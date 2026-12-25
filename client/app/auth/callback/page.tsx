"use client";

import { useEffect, useRef } from "react";
import { useCurrentUser } from "@/hooks/use-auth";
import { loginPath, takeDestination } from "@/lib/auth-navigation";
import { Spinner } from "@/components/ui/spinner";

export default function AuthCallbackPage() {
  const { data, isPending, error } = useCurrentUser();
  const finished = useRef(false);
  useEffect(() => {
    if (isPending || finished.current) return;
    finished.current = true;
    const next = takeDestination();
    location.replace(data && !error ? next : loginPath(next, "session"));
  }, [data, error, isPending]);
  return <div className="m-auto flex items-center gap-3"><Spinner /> Finishing GitHub sign-in…</div>;
}
