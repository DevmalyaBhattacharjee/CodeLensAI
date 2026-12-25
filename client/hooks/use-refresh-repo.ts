"use client";

import { useRepoMutation } from "@/hooks/use-repos";
import { api } from "@/lib/api";

export function useRefreshRepo() {
  return useRepoMutation(api.refreshRepo);
}
