import { Suspense } from "react";
import { RequireAuth } from "@/components/providers/require-auth";
import { RepositoryChat } from "@/components/chat/repository-chat";
import { Spinner } from "@/components/ui/spinner";

export const metadata = { title: "Repository chat | CodeLens AI" };

export default function ChatPage() {
  return (
    <Suspense fallback={<Spinner className="m-auto" />}>
      <RequireAuth><RepositoryChat /></RequireAuth>
    </Suspense>
  );
}
