"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ApiError, createPost } from "@/lib/api";

// 태그 오류는 "tags" 또는 "tags[0]"처럼 올 수 있다.
function fieldError(errors: Record<string, string>, name: string) {
  return Object.entries(errors).find(([key]) => key === name || key.startsWith(`${name}[`))?.[1];
}

export default function WritePage() {
  const router = useRouter();
  const [sending, setSending] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});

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
      <form onSubmit={handleSubmit} className="space-y-4">
        {message && <p role="alert" className={errorText}>{message}</p>}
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
            disabled
            aria-describedby="review-hint"
            className="rounded border border-gray-300 px-4 py-1.5 disabled:cursor-not-allowed disabled:opacity-50"
          >
            AI로 점검
          </button>
          <span id="review-hint" className="text-sm text-gray-500">Day 5에 연결 예정</span>
        </div>
      </form>
    </div>
  );
}
