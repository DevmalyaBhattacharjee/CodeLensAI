"use client";

import { useRepoMutation } from "@/hooks/use-repos";
import { api } from "@/lib/api";

export function useRemoveRepo() {
  return useRepoMutation(api.removeRepo);
}
