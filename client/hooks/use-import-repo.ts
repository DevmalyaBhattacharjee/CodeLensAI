"use client";

import { useRepoMutation } from "@/hooks/use-repos";
import { api } from "@/lib/api";

export function useImportRepo() {
  return useRepoMutation(api.importRepo);
}
