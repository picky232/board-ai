"use client";

import { useState } from "react";
import { ApiError, getSummary } from "@/lib/api";

/** 상세 화면의 "AI 요약". 요약은 서버가 미리 만들어 저장해 두므로 보통 바로 나온다. */
export default function SummaryButton({ postId }: { postId: number }) {
  const [summary, setSummary] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  async function handleClick() {
    setLoading(true);
    setError(null);
    try {
      setSummary((await getSummary(postId)).summary);
    } catch (e) {
      setError((e instanceof ApiError && e.problem.detail) || "요약을 가져오지 못했어요.");
    } finally {
      setLoading(false);
    }
  }

  return (
    <section aria-label="AI 요약" className="space-y-2">
      <button
        type="button"
        onClick={handleClick}
        disabled={loading}
        aria-expanded={summary !== null}
        aria-controls="ai-summary"
        className="rounded border border-gray-300 px-3 py-1.5 text-sm hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-50"
      >
        {loading ? "요약하는 중…" : "AI 요약"}
      </button>
      <div id="ai-summary" aria-live="polite">
        {summary && (
          <p className="whitespace-pre-wrap rounded-lg bg-indigo-50 px-4 py-3 text-sm leading-6 text-indigo-950">
            {summary}
          </p>
        )}
        {error && <p role="alert" className="text-sm text-red-600">{error}</p>}
      </div>
    </section>
  );
}
