"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { ApiError, checkDraft, createPost } from "@/lib/api";
import { onDraft } from "@/lib/draft";
import type { AgentResult } from "@/lib/types";

// 태그 오류는 "tags" 또는 "tags[0]"처럼 올 수 있다.
function fieldError(errors: Record<string, string>, name: string) {
  return Object.entries(errors).find(([key]) => key === name || key.startsWith(`${name}[`))?.[1];
}

export default function WritePage() {
  const router = useRouter();
  const [sending, setSending] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const form = useRef<HTMLFormElement>(null);
  const [checking, setChecking] = useState(false);
  const [check, setCheck] = useState<AgentResult | null>(null);
  const [checkError, setCheckError] = useState<string | null>(null);
  const [draftNotice, setDraftNotice] = useState<string | null>(null);

  // AI 도우미의 "이 초안으로 글쓰기": 제목·태그는 채우고, 본문은 비어 있을 때만 구성(소제목)으로 채운다(쓰던 글을 덮지 않게).
  useEffect(
    () =>
      onDraft((draft) => {
        const fields = form.current?.elements;
        if (!fields) return;
        const field = (name: string) => fields.namedItem(name) as HTMLInputElement | HTMLTextAreaElement;
        field("title").value = draft.title;
        field("tags").value = draft.tags.map((t) => t.name).join(", ");
        const body = field("body");
        const filledBody = !body.value.trim();
        if (filledBody) body.value = draft.outline.map((line) => `■ ${line}\n\n`).join("");
        setDraftNotice(
          filledBody
            ? "AI 초안을 넣었어요. 소제목 아래에 내용을 채워 주세요."
            : "AI 초안의 제목과 태그를 넣었어요. 쓰던 본문은 그대로 두었어요.",
        );
      }),
    [],
  );

  async function handleCheck() {
    const data = new FormData(form.current!);
    const title = String(data.get("title")).trim();
    const body = String(data.get("body")).trim();
    setCheck(null);
    if (!title || !body) {
      setCheckError("점검하려면 제목과 본문을 먼저 써 주세요.");
      return;
    }
    setChecking(true);
    setCheckError(null);
    try {
      setCheck(await checkDraft(title, body));
    } catch (err) {
      setCheckError((err instanceof ApiError && err.problem.detail) || "점검하지 못했어요. 잠시 후 다시 시도해 주세요.");
    } finally {
      setChecking(false);
    }
  }

  async function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    setSending(true);
    setMessage(null);
    setErrors({});
    try {
      const post = await createPost({
        title: String(data.get("title")),
        body: String(data.get("body")),
        author: String(data.get("author")),
        tags: String(data.get("tags"))
          .split(",")
          .map((t) => t.trim())
          .filter(Boolean),
      });
      router.push(`/posts/${post.id}`);
    } catch (err) {
      const problem = err instanceof ApiError ? err.problem : null;
      setMessage(problem?.detail ?? "글을 등록하지 못했어요.");
      setErrors(problem?.errors ?? {});
      setSending(false);
    }
  }

  const input = "w-full rounded border border-gray-300 px-2 py-1";
  const errorText = "text-sm text-red-600";

  return (
    <div className="space-y-6">
      <Link href="/" className="text-sm text-gray-500 hover:underline">← 목록으로</Link>
      <h1 className="text-2xl font-bold">게시글 작성</h1>
      <form ref={form} onSubmit={handleSubmit} className="space-y-4">
        {message && <p role="alert" className={errorText}>{message}</p>}
        {draftNotice && <p role="status" className="text-sm text-indigo-700">{draftNotice}</p>}
        <div className="space-y-1">
          <label htmlFor="title" className="block text-sm font-medium">제목</label>
          <input id="title" name="title" className={input} />
          {fieldError(errors, "title") && <p className={errorText}>{fieldError(errors, "title")}</p>}
        </div>
        <div className="space-y-1">
          <label htmlFor="body" className="block text-sm font-medium">본문</label>
          <textarea id="body" name="body" rows={10} className={input} />
          {fieldError(errors, "body") && <p className={errorText}>{fieldError(errors, "body")}</p>}
        </div>
        <div className="space-y-1">
          <label htmlFor="author" className="block text-sm font-medium">작성자</label>
          <input id="author" name="author" className={input} />
          {fieldError(errors, "author") && <p className={errorText}>{fieldError(errors, "author")}</p>}
        </div>
        <div className="space-y-1">
          <label htmlFor="tags" className="block text-sm font-medium">태그 (쉼표로 구분)</label>
          <input id="tags" name="tags" placeholder="예: OS, 스레드" className={input} />
          {fieldError(errors, "tags") && <p className={errorText}>{fieldError(errors, "tags")}</p>}
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <button
            type="submit"
            disabled={sending}
            className="rounded bg-gray-900 px-4 py-1.5 text-white disabled:opacity-50"
          >
            {sending ? "등록 중…" : "등록"}
          </button>
          <button
            type="button"
            onClick={handleCheck}
            disabled={checking}
            className="rounded border border-gray-300 px-4 py-1.5 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {checking ? "점검 중…" : "AI로 점검"}
          </button>
          <span className="text-sm text-gray-500" aria-live="polite">
            {checking ? "비슷한 글, 제목, 태그를 살펴보고 있어요. 1분쯤 걸릴 수 있어요." : "비슷한 글, 제목 개선안, 태그를 추천해요"}
          </span>
        </div>
      </form>
      {checkError && <p role="alert" className={errorText}>{checkError}</p>}
      {check && <CheckResult result={check} />}
    </div>
  );
}

const TOOL_LABELS: Record<string, string> = {
  detect_duplicate: "비슷한 글 찾기",
  get_post: "가장 비슷한 글 읽기",
  suggest_tags: "태그 추천",
  create_post_draft: "제목 개선안",
};

function CheckResult({ result }: { result: AgentResult }) {
  const report = result.check;
  return (
    <section aria-label="AI 점검 결과" className="space-y-4 rounded border border-gray-200 p-4">
      <p className="font-medium">{result.answer}</p>
      {report?.candidates && report.candidates.length > 0 && (
        <div className="space-y-1">
          <h2 className="text-sm font-semibold">비슷한 글</h2>
          <ul className="space-y-1 text-sm">
            {report.candidates.map((c) => (
              <li key={c.postId}>
                <Link href={`/posts/${c.postId}`} target="_blank" className="text-blue-700 hover:underline">
                  {c.title}
                </Link>{" "}
                <span className="text-gray-500">{c.level === "DUPLICATE" ? "중복 의심" : "비슷함"}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
      {report?.suggestedTitle && (
        <div className="space-y-1">
          <h2 className="text-sm font-semibold">제목 개선안</h2>
          <p className="text-sm">{report.suggestedTitle}</p>
        </div>
      )}
      {report?.tags && report.tags.length > 0 && (
        <div className="space-y-1">
          <h2 className="text-sm font-semibold">추천 태그</h2>
          <p className="text-sm">
            {report.tags.map((t) => `#${t.name}${t.existing ? "" : " (새 태그)"}`).join("  ")}
          </p>
        </div>
      )}
      <div className="space-y-1">
        <h2 className="text-sm font-semibold">사용한 도구 (MCP)</h2>
        <ul className="space-y-0.5 text-sm text-gray-600">
          {result.steps.map((step, i) => (
            <li key={i}>
              {step.ok ? "✓" : "✗"} {TOOL_LABELS[step.tool] ?? step.tool} <code>{step.tool}</code>{" "}
              {(step.millis / 1000).toFixed(1)}초{step.message && <span className="text-red-600" title={step.error ?? undefined}> {step.message}</span>}
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}
