"use client";

import { useMutation } from "@tanstack/react-query";
import { api } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";

export function useDiscovery() {
  return useMutation({
    mutationKey: queryKeys.github.discover,
    mutationFn: api.discover,
    retry: false,
  });
}
