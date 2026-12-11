"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { ApiError, createComment } from "@/lib/api";

export default function CommentForm({ postId }: { postId: number }) {
  const router = useRouter();
  const [sending, setSending] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});

  async function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const data = new FormData(form);
    setSending(true);
    setMessage(null);
    setErrors({});
    try {
      await createComment(postId, {
        author: String(data.get("author")),
        body: String(data.get("body")),
      });
      form.reset();
      router.refresh();
    } catch (err) {
      const problem = err instanceof ApiError ? err.problem : null;
      setMessage(problem?.detail ?? "댓글을 등록하지 못했어요.");
      setErrors(problem?.errors ?? {});
    } finally {
      setSending(false);
    }
  }

  return (
    <form onSubmit={handleSubmit} className="space-y-3 rounded border border-gray-200 p-4">
      {message && <p role="alert" className="text-sm text-red-600">{message}</p>}
      <div className="space-y-1">
        <label htmlFor="comment-author" className="block text-sm font-medium">작성자</label>
        <input id="comment-author" name="author" className="w-full rounded border border-gray-300 px-2 py-1" />
        {errors.author && <p className="text-sm text-red-600">{errors.author}</p>}
      </div>
      <div className="space-y-1">
        <label htmlFor="comment-body" className="block text-sm font-medium">내용</label>
        <textarea id="comment-body" name="body" rows={3} className="w-full rounded border border-gray-300 px-2 py-1" />
        {errors.body && <p className="text-sm text-red-600">{errors.body}</p>}
      </div>
      <button
        type="submit"
        disabled={sending}
        className="rounded bg-gray-900 px-4 py-1.5 text-sm text-white disabled:opacity-50"
      >
        {sending ? "등록 중…" : "댓글 등록"}
      </button>
    </form>
  );
}
