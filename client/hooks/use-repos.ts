"use client";

import { useMutation, useQueries, useQuery, useQueryClient } from "@tanstack/react-query";
import { useCurrentUser } from "@/hooks/use-auth";
import { api, type IndexStatus, type Repository } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";

export function processing(status: IndexStatus) {
  return status === "PENDING" || status === "INDEXING";
}

export function useRepos() {
  const { data: user } = useCurrentUser();
  const client = useQueryClient();
  const queryKey = queryKeys.repos.imported(user?.id);
  const repos = useQuery({
    queryKey,
    queryFn: api.importedRepos,
    enabled: !!user,
  });
  // Keep tracking active jobs even if a card is hidden by filters or pagination.
  const jobs = useQueries({
    queries: (repos.data ?? []).filter(repo => processing(repo.indexStatus)).map(repo => ({
      queryKey: [...queryKeys.repos.status(repo.id), user?.id],
      queryFn: async ({ signal }: { signal: AbortSignal }) => {
        const status = await api.indexStatus(repo.id, signal);
        if (!signal.aborted) {
          client.setQueryData<Repository[]>(queryKey, list => list?.map(item =>
            item.id === repo.id ? { ...item, ...status } : item));
          if (!processing(status.indexStatus)) void client.invalidateQueries({ queryKey });
        }
        return status;
      },
      refetchInterval: 2000,
      retry: false,
    })),
  });
  return { ...repos, pollingError: jobs.find(job => job.error)?.error };
}

export function useRepoMutation<Input, Output>(mutationFn: (input: Input) => Promise<Output>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn,
    retry: false,
    // Failed refreshes can mark the association unavailable.
    onSettled: () => client.invalidateQueries({ queryKey: queryKeys.repos.all }),
  });
}

export function canChat(repo: Repository) {
  return !repo.unavailable && !repo.isPrivate && repo.visibility === "public" &&
    repo.indexStatus === "READY" && !!repo.indexedCommitSha &&
    repo.sourceCommitSha === repo.indexedCommitSha;
}
