import Markdown, { type Components } from "react-markdown";
import { ArrowUpRight, FileCode2, Sparkles } from "lucide-react";
import { CodeBlock, CodeBlockHeader, CodeBlockTitle, CodeBlockCopyButton,
  CodeBlockContent, CodeBlockLine } from "@/components/ui/code-block";
import { useHighlightedCode } from "@/hooks/use-highlighted-code";
import type { ChatMessage } from "@/lib/api";

function Snippet({ text, language }: { text: string; language: string }) {
  const lines = useHighlightedCode(text, language);
  return (
    <CodeBlock className="my-3 bg-background">
      <CodeBlockHeader>
        <CodeBlockTitle className="mr-auto">{language || "Code"}</CodeBlockTitle>
        <CodeBlockCopyButton value={text} aria-label="Copy code" />
      </CodeBlockHeader>
      <CodeBlockContent>{lines.map((line, i) => <CodeBlockLine key={i}>{line}</CodeBlockLine>)}</CodeBlockContent>
    </CodeBlock>
  );
}

const components: Components = {
  pre({ node, children }) {
    const code = node?.children[0];
    if (code?.type !== "element" || code.children[0]?.type !== "text") return <pre>{children}</pre>;
    const language = /language-([\w+-]+)/.exec(String(code.properties.className))?.[1] ?? "";
    return <Snippet text={code.children[0].value} language={language.toLowerCase()} />;
  },
  code: ({ children }) => <code className="rounded bg-foreground/10 px-1 py-0.5 text-sm">{children}</code>,
  a: ({ href, children }) => href?.startsWith("https://")
    ? <a className="underline" target="_blank" rel="noopener noreferrer" href={href}>{children}</a>
    : <>{children}</>,
  img: ({ alt }) => <>{alt}</>,
};

export function Message({ message }: { message: ChatMessage }) {
  const user = message.role === "USER";
  return (
    <article className={user ? "ml-auto w-fit max-w-[92%]" : "min-w-0"} aria-label={user ? "You" : "CodeLens AI"}>
      {!user && <div className="mb-2 flex items-center gap-2 text-sm font-semibold">
        <Sparkles className="size-4 text-indigo-500" /> CodeLens AI
      </div>}
      <div className={user ? "rounded-3xl rounded-br-md bg-muted px-5 py-3" : ""}>
        <div className="space-y-3 leading-7 wrap-anywhere [&_p]:whitespace-pre-wrap [&_ul]:list-disc [&_ol]:list-decimal [&_ul]:pl-6 [&_ol]:pl-6 [&_blockquote]:border-l-2 [&_blockquote]:pl-4 [&_h1]:text-xl [&_h2]:text-lg [&_h1]:font-bold [&_h2]:font-semibold [&_h3]:font-semibold">
          <Markdown skipHtml components={components}>{message.content}</Markdown>
        </div>
      </div>
      {!!message.citations.length && <div className="mt-4 flex flex-wrap gap-2">
        {message.citations.map(c => /^https:\/\/github\.com\/[^/]+\/[^/]+\/blob\/[a-f0-9]{40}\//.test(c.githubUrl) &&
          <a key={c.githubUrl} href={c.githubUrl} target="_blank" rel="noopener noreferrer"
            className="flex max-w-full items-center gap-2 rounded-lg border bg-card px-2.5 py-2 text-xs hover:bg-muted">
            <FileCode2 className="size-4 shrink-0 text-indigo-500" />
            <span className="wrap-anywhere">{c.filePath}{c.startLine && " #L" + c.startLine}
              {c.endLine && c.endLine !== c.startLine && "-L" + c.endLine}</span>
            <ArrowUpRight className="size-3 shrink-0" />
          </a>)}
      </div>}
      <div className={"mt-1 flex items-center gap-2 text-xs text-muted-foreground " + (user ? "justify-end" : "")}>
        {message.status === "FAILED" && <span>Answer failed</span>}
        <CodeBlockCopyButton aria-label="Copy message" value={message.content} />
      </div>
    </article>
  );
}
