"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";

export function useCurrentUser() {
  return useQuery({
    queryKey: queryKeys.auth.me(),
    queryFn: api.me,
    staleTime: 30_000,
    refetchOnWindowFocus: "always",
    retry: false,
  });
}

export function useLogout() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: api.logout,
    retry: false,
    onSuccess: () => {
      client.clear();
      window.location.replace("/login?logout=1");
    },
  });
}
